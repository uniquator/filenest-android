package me.uq.filenest

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageFolderManagerTest {

    @Test
    fun testRequiredSubfoldersContainsQr() {
        val subfolders = StorageFolderManager.REQUIRED_SUBFOLDERS
        assertTrue(subfolders.contains("QR"))
        assertTrue(subfolders.contains("PDF"))
        assertTrue(subfolders.contains("Images"))
        assertTrue(subfolders.contains("Audio"))
        assertTrue(subfolders.contains("UserProducedDocuments"))
        assertTrue(subfolders.contains("BugReport"))
    }

    @Test
    fun testFilenestFolderNameMatching() {
        val validNames = listOf(
            "Filenest",
            "filenest",
            "filenest folder",
            "folder for filenest",
            "My Filenest Storage"
        )
        validNames.forEach { name ->
            assertTrue(name.lowercase().contains("filenest"))
        }

        val invalidNames = listOf(
            "Documents",
            "Downloads",
            "DCIM",
            "CustomFolder"
        )
        invalidNames.forEach { name ->
            assertFalse(name.lowercase().contains("filenest"))
        }
    }

    @Test
    fun testRestrictedFolderUriParsing() {
        val documentsTreeUriString = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
        val decoded = documentsTreeUriString.replace("%3A", ":")
        val treeId = decoded.lowercase().substringAfter("/tree/").substringBefore("/document/")
        val relativePath = if (treeId.contains(":")) treeId.substringAfter(":") else treeId
        val firstSegment = relativePath.split('/').firstOrNull() ?: ""

        org.junit.Assert.assertEquals("documents", firstSegment)
        assertFalse(firstSegment == "android")
        assertFalse(firstSegment == "download")
        assertFalse(firstSegment == "dcim")
    }

    @Test
    fun testRequiredSubfoldersPreservedInDefaultStorage() {
        val expectedSubfolders = listOf("PDF", "Images", "Audio", "QR", "UserProducedDocuments", "BugReport")
        val requiredSubfolders = StorageFolderManager.REQUIRED_SUBFOLDERS
        org.junit.Assert.assertEquals(expectedSubfolders.size, requiredSubfolders.size)
        expectedSubfolders.forEach { subfolder ->
            assertTrue(requiredSubfolders.contains(subfolder))
        }
    }
}
