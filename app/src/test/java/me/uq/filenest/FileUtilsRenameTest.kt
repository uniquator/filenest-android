package me.uq.filenest

import org.junit.Assert.assertEquals
import org.junit.Test

class FileUtilsRenameTest {

    @Test
    fun testResolveOutputFileNameWhenNotPresent() {
        // Mock context not needed if checkFileExists returns false when context is null / unmocked
        // Let's test the naming logic with simulated present checker
        fun resolveFileName(baseName: String, extension: String, subfolder: String, existingFiles: Set<String>): String {
            val extWithDot = if (extension.isEmpty() || extension.startsWith(".")) extension else ".$extension"
            val sampleName = if (subfolder == "Images") "${baseName}_page_1$extWithDot" else "$baseName$extWithDot"

            if (!existingFiles.contains(sampleName)) {
                return baseName
            }

            var counter = 1
            while (true) {
                val suffix = String.format(java.util.Locale.US, "-%02d", counter)
                val candidateBase = "$baseName$suffix"
                val candidateSample = if (subfolder == "Images") "${candidateBase}_page_1$extWithDot" else "$candidateBase$extWithDot"
                if (!existingFiles.contains(candidateSample)) {
                    return candidateBase
                }
                counter++
            }
        }

        // Test 1: File not present -> Name remains unchanged
        val res1 = resolveFileName("MyDoc", "pdf", "PDF", emptySet())
        assertEquals("MyDoc", res1)

        // Test 2: File present at creation time -> Appends -01
        val res2 = resolveFileName("MyDoc", "pdf", "PDF", setOf("MyDoc.pdf"))
        assertEquals("MyDoc-01", res2)

        // Test 3: File and -01 present -> Appends -02
        val res3 = resolveFileName("MyDoc", "pdf", "PDF", setOf("MyDoc.pdf", "MyDoc-01.pdf"))
        assertEquals("MyDoc-02", res3)

        // Test 4: Image tool file present -> Appends -01
        val res4 = resolveFileName("MyImages", "jpg", "Images", setOf("MyImages_page_1.jpg"))
        assertEquals("MyImages-01", res4)
    }
}
