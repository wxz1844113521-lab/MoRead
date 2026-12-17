package com.mozhi.reader.feature.illustrationexport.portable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableBookPackageTest {
    @Test
    fun packageRoundTripsWithoutDatabaseIdentityOrCredentialFields() {
        val packageData = samplePackage()

        val encoded = PortableBookPackageCodec.encode(packageData)
        val decoded = PortableBookPackageCodec.decode(encoded)

        assertEquals(packageData, decoded)
        assertEquals(2, decoded.manifest.schemaVersion)
        assertFalse(encoded.contains("bookId"))
        assertFalse(encoded.contains("apiKey"))
        assertFalse(encoded.contains("token"))
        assertFalse(encoded.contains("worldbooks"))
        assertTrue(encoded.contains("assets/illustrations/chapter-1.png"))
    }

    @Test
    fun rejectsUnsupportedFormatVersion() {
        val packageData = samplePackage().copy(
            manifest = samplePackage().manifest.copy(formatVersion = 2)
        )

        assertThrows(IllegalArgumentException::class.java) {
            PortableBookPackageCodec.encode(packageData)
        }
    }

    @Test
    fun rejectsAssetsThatAreNotDeclaredOrOutsideAssetsDirectory() {
        val undeclared = samplePackage().copy(
            illustrations = listOf(samplePackage().illustrations.single().copy(assetPath = "assets/missing.png"))
        )
        val misplaced = samplePackage().copy(
            illustrations = listOf(samplePackage().illustrations.single().copy(assetPath = "book.json"))
        )

        assertThrows(IllegalArgumentException::class.java) { PortableBookPackageCodec.validate(undeclared) }
        assertThrows(IllegalArgumentException::class.java) { PortableBookPackageCodec.validate(misplaced) }
    }

    @Test
    fun rejectsDuplicatePortableCharacterKeys() {
        val characters = listOf(
            PortableCharacter("character-1", "林晚"),
            PortableCharacter("character-1", "林小姐")
        )

        assertThrows(IllegalArgumentException::class.java) {
            PortableBookPackageCodec.validate(samplePackage().copy(characters = characters))
        }
    }

    @Test
    fun manifestCannotListItself() {
        val packageData = samplePackage().copy(
            manifest = samplePackage().manifest.copy(files = samplePackage().manifest.files +
                PortableArchiveFile("manifest.json", 80, HASH, "application/json"))
        )

        assertThrows(IllegalArgumentException::class.java) { PortableBookPackageCodec.validate(packageData) }
    }

    private fun samplePackage(): PortableBookPackage {
        val files = listOf(
            PortableArchiveFile("book.json", 120, HASH, "application/json"),
            PortableArchiveFile("assets/illustrations/chapter-1.png", 2048, HASH, "image/png")
        )
        return PortableBookPackage(
            manifest = PortableBookManifest(exportedAtEpochMillis = 1, sourceTitle = "原书名", files = files),
            book = PortableBookConfiguration(title = "导入后的书名", visualStyleTags = listOf("ink")),
            characters = listOf(
                PortableCharacter(
                    portableKey = "lin-wan", displayName = "林晚",
                    looks = listOf(PortableCharacterLook(
                        portableId = "look-1", label = "初始造型", sinceChapter = 0,
                        features = mapOf("hair" to "black")
                    ))
                )
            ),
            illustrations = listOf(
                PortableIllustration("image-1", 0, "初遇", "portrait", "assets/illustrations/chapter-1.png", "image/png")
            )
        )
    }

    private companion object {
        const val HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    }
}
