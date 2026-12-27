"""Zero-Java helper to trigger, monitor and download MoRead GitHub Actions cloud verification."""
from pathlib import Path
import argparse
import io
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile

WORKFLOW_FILE = "cloud-dev-verify.yml"
API_ROOT = "https://api.github.com"


def git_output(*args: str) -> str:
    proc = subprocess.run(["git", *args], text=True, capture_output=True, check=True)
    return proc.stdout.strip()


def resolve_repo(remote: str, explicit_repo: str) -> str:
    if explicit_repo:
        return explicit_repo.strip()
    url = git_output("remote", "get-url", remote)
    match = re.search(r"github\.com[:/]([^/]+/[^/.]+?)(?:\.git)?$", url)
    if not match:
        raise RuntimeError(f"无法从 remote '{remote}' 解析 GitHub 仓库：{url}")
    return match.group(1)


def resolve_branch(explicit_branch: str) -> str:
    return explicit_branch.strip() if explicit_branch else git_output("branch", "--show-current")


def resolve_token() -> str:
    for env_key in ("GH_TOKEN", "GITHUB_TOKEN"):
        value = os.environ.get(env_key, "").strip()
        if value:
            return value
    proc = subprocess.run(
        ["git", "credential", "fill"],
        input="protocol=https\nhost=github.com\n\n",
        text=True,
        capture_output=True,
    )
    for line in proc.stdout.splitlines():
        if line.startswith("password="):
            token = line.split("=", 1)[1].strip()
            if token:
                return token
    raise RuntimeError("未找到 GitHub 凭据；请先设置 GH_TOKEN 或确认 git credential manager 已登录 github.com。")


class _NoAuthRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def api_request(method: str, path: str, token: str, payload: dict | None = None, raw: bool = False):
    url = path if path.startswith("http") else f"{API_ROOT}{path}"
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "MoRead-CloudVerify",
    }
    if data is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    opener = urllib.request.build_opener(_NoAuthRedirect)
    try:
        try:
            resp = opener.open(req, timeout=60)
        except urllib.error.HTTPError as redirect_err:
            if redirect_err.code in (301, 302, 303, 307):
                location = redirect_err.headers.get("Location", "")
                resp = urllib.request.urlopen(location, timeout=60)
            else:
                raise
        with resp:
            body = resp.read()
            if raw:
                return body
            return json.loads(body.decode("utf-8")) if body else {}
    except urllib.error.HTTPError as err:
        detail = err.read().decode("utf-8", errors="replace")[:400]
        raise RuntimeError(f"GitHub API HTTP {err.code}: {detail}") from err


def list_runs(repo: str, token: str, branch: str, limit: int = 5) -> list[dict]:
    query = urllib.parse.urlencode({"per_page": str(limit), **({"branch": branch} if branch else {})})
    data = api_request("GET", f"/repos/{repo}/actions/workflows/{WORKFLOW_FILE}/runs?{query}", token)
    return data.get("workflow_runs", [])


def cmd_dispatch(args, repo: str, token: str) -> int:
    branch = resolve_branch(args.branch)
    apk_variant = "debug" if args.mode == "fast-apk" else args.apk_variant
    inputs = {
        "mode": args.mode,
        "test_filter": args.test_filter,
        "preview_test": args.preview_test,
        "build_apk": bool(args.build_apk),
        "apk_variant": apk_variant,
    }
    if getattr(args, "release_tag", ""):
        inputs["release_tag"] = args.release_tag.strip()
    if getattr(args, "release_title", ""):
        inputs["release_title"] = args.release_title.strip()
    payload = {
        "ref": branch,
        "inputs": inputs,
    }
    api_request("POST", f"/repos/{repo}/actions/workflows/{WORKFLOW_FILE}/dispatches", token, payload=payload)
    print(f"已触发云端工作流 {WORKFLOW_FILE}（仓库={repo}，分支={branch}，模式={args.mode}，变体={apk_variant}）")
    return 0


def cmd_status(args, repo: str, token: str) -> int:
    branch = resolve_branch(args.branch) if not args.all_branches else ""
    runs = list_runs(repo, token, branch, limit=args.limit)
    if not runs:
        print("暂无云端运行记录。")
        return 0
    for run in runs:
        print(
            f"#{run['id']} | {run['head_branch']} | {run['status']}/{run.get('conclusion') or '-'} | "
            f"{run['created_at']} | {run['html_url']}"
        )
    return 0


def cmd_wait(args, repo: str, token: str) -> int:
    branch = resolve_branch(args.branch)
    run_id = args.run_id
    deadline = time.time() + args.timeout
    while not run_id and time.time() < deadline:
        runs = list_runs(repo, token, branch, limit=1)
        if runs:
            run_id = runs[0]["id"]
            break
        time.sleep(args.interval)
    if not run_id:
        raise RuntimeError("超时未检测到新的云端运行记录。")
    while time.time() < deadline:
        run = api_request("GET", f"/repos/{repo}/actions/runs/{run_id}", token)
        status = run.get("status", "")
        conclusion = run.get("conclusion") or "-"
        print(f"[run #{run_id}] status={status} conclusion={conclusion} url={run.get('html_url', '')}")
        if status == "completed":
            return 0 if conclusion == "success" else 2
        time.sleep(args.interval)
    raise RuntimeError(f"等待 run #{run_id} 超时。")


def cmd_download(args, repo: str, token: str) -> int:
    branch = resolve_branch(args.branch)
    run_id = args.run_id
    if not run_id:
        runs = list_runs(repo, token, branch, limit=5)
        completed = [r for r in runs if r.get("status") == "completed"]
        target = completed[0] if completed else (runs[0] if runs else None)
        if not target:
            raise RuntimeError("未找到可下载的云端运行记录。")
        run_id = target["id"]
    artifacts = api_request("GET", f"/repos/{repo}/actions/runs/{run_id}/artifacts", token).get("artifacts", [])
    matched = [a for a in artifacts if a.get("name") == args.artifact and not a.get("expired")]
    if not matched:
        names = [a.get("name") for a in artifacts]
        raise RuntimeError(f"run #{run_id} 未找到产物 '{args.artifact}'，可用产物：{names}")
    zip_bytes = api_request("GET", matched[0]["archive_download_url"], token, raw=True)
    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(zip_bytes)) as zf:
        zf.extractall(out_dir)
        files = zf.namelist()
    print(f"已下载并解压 run #{run_id} 产物 '{args.artifact}' 至 {out_dir.resolve()}（共 {len(files)} 个文件）")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--remote", default="fork", help="Git remote 名称（默认 fork）")
    parser.add_argument("--repo", default="", help="显式指定 owner/repo")
    sub = parser.add_subparsers(dest="command", required=True)

    p_disp = sub.add_parser("dispatch", help="手动触发云端验证/UI渲染")
    p_disp.add_argument("--branch", default="")
    p_disp.add_argument(
        "--mode",
        default="changed-and-preview",
        choices=["changed-and-preview", "ui-preview-only", "filtered-tests", "full-unit-tests", "apk-only", "fast-apk"],
    )
    p_disp.add_argument("--test-filter", default="")
    p_disp.add_argument("--preview-test", default="")
    p_disp.add_argument("--build-apk", action="store_true")
    p_disp.add_argument("--apk-variant", default="performance", choices=["performance", "debug"])
    p_disp.add_argument("--release-tag", default="")
    p_disp.add_argument("--release-title", default="")

    p_stat = sub.add_parser("status", help="查看最近云端运行状态")
    p_stat.add_argument("--branch", default="")
    p_stat.add_argument("--all-branches", action="store_true")
    p_stat.add_argument("--limit", type=int, default=5)

    p_wait = sub.add_parser("wait", help="等待云端运行结束")
    p_wait.add_argument("--branch", default="")
    p_wait.add_argument("--run-id", type=int, default=0)
    p_wait.add_argument("--interval", type=int, default=15)
    p_wait.add_argument("--timeout", type=int, default=1800)

    p_dl = sub.add_parser("download", help="下载并解压云端产物（默认 UI 预览画廊）")
    p_dl.add_argument("--branch", default="")
    p_dl.add_argument("--run-id", type=int, default=0)
    p_dl.add_argument("--artifact", default="cloud-ui-preview")
    p_dl.add_argument("--out", default="app/build/outputs/ui-preview/cloud")
    return parser


def main() -> int:
    args = build_parser().parse_args()
    repo = resolve_repo(args.remote, args.repo)
    token = resolve_token()
    handlers = {"dispatch": cmd_dispatch, "status": cmd_status, "wait": cmd_wait, "download": cmd_download}
    return handlers[args.command](args, repo, token)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)
