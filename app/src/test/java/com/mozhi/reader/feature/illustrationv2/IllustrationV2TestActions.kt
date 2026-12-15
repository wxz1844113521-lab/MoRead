package com.mozhi.reader.feature.illustrationv2

internal open class IllustrationV2TestActions : IllustrationActions {
    override fun onBack() {}
    override fun onOpenStoryboard() {}
    override fun onOpenCharacters() {}
    override fun onOpenSettings() {}
    override fun onOpenRules() {}
    override fun onInstructionChange(value: String) {}
    override fun onAnalyze() {}
    override fun onOpenShot(shotId: String) {}
    override fun onSelectVersion(shotId: String, versionId: String) {}
    override fun onReview(shotId: String) {}
    override fun onGenerate(shotId: String) {}
    override fun onAdopt(shotId: String, versionId: String) {}
    override fun onPause() {}
    override fun onResumeNotStarted() {}
    override fun onResolveUnknown(shotId: String) {}
    override fun onCharacterSelected(characterId: String, selected: Boolean) {}
    override fun onAppearanceSelected(characterId: String, appearanceId: String) {}
    override fun onOutfitSelected(characterId: String, outfitId: String) {}
    override fun onAdvancedExpanded(expanded: Boolean) {}
}
