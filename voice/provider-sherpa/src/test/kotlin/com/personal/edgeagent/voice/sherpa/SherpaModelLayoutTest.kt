package com.personal.edgeagent.voice.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SherpaModelLayoutTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun folderWith(vararg names: String): File = temp.newFolder().also { dir ->
        names.forEach { File(dir, it).writeText("x") }
    }

    @Test
    fun fullPrecisionIsPreferredForEveryPart() {
        val dir = folderWith(
            "encoder-epoch-99-avg-1.onnx", "encoder-epoch-99-avg-1.int8.onnx",
            "decoder-epoch-99-avg-1.onnx", "decoder-epoch-99-avg-1.int8.onnx",
            "joiner-epoch-99-avg-1.onnx", "joiner-epoch-99-avg-1.int8.onnx",
            "tokens.txt", "asset.properties", "README.md",
        )
        val layout = SherpaModelLayout.resolve(dir)!!
        assertEquals("encoder-epoch-99-avg-1.onnx", layout.encoder.name)
        assertEquals("decoder-epoch-99-avg-1.onnx", layout.decoder.name)
        assertEquals("joiner-epoch-99-avg-1.onnx", layout.joiner.name)
        assertEquals("tokens.txt", layout.tokens.name)
    }

    @Test
    fun anInt8OnlyPartIsUsedWhenItIsAllThereIs() {
        val dir = folderWith("encoder.onnx", "decoder.onnx", "joiner.int8.onnx", "tokens.txt")
        assertEquals("joiner.int8.onnx", SherpaModelLayout.resolve(dir)!!.joiner.name)
    }

    @Test
    fun aModelWithOnlyOnePrecisionStillResolves() {
        val dir = folderWith("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")
        assertNotNull(SherpaModelLayout.resolve(dir))
    }

    @Test
    fun theModelFamilyComesFromTheBundleManifestAndDefaultsToAutoDetect() {
        val plain = folderWith("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")
        assertEquals("", SherpaModelLayout.resolve(plain)!!.modelType)
        assertEquals("modified_beam_search", SherpaModelLayout.resolve(plain)!!.decodingMethod)
        File(plain, "asset.properties").writeText("kind=STT\nmodelType= zipformer \ndecodingMethod=greedy_search\n")
        assertEquals("zipformer", SherpaModelLayout.resolve(plain)!!.modelType)
        assertEquals("greedy_search", SherpaModelLayout.resolve(plain)!!.decodingMethod)
    }

    @Test
    fun aMissingPartMeansNoLayout() {
        assertNull(SherpaModelLayout.resolve(folderWith("encoder.onnx", "decoder.onnx", "tokens.txt")))
        assertNull(SherpaModelLayout.resolve(folderWith("encoder.onnx", "decoder.onnx", "joiner.onnx")))
        assertNull(SherpaModelLayout.resolve(temp.newFolder()))
        assertNull(SherpaModelLayout.resolve(File(temp.root, "not-there")))
    }
}
