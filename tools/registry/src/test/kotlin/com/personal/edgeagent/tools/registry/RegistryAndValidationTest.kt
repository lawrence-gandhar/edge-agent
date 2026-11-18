package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

private val SPEC = ToolSpec(
    parameters = listOf(
        ToolParam.Text("query", "What to find", maxLength = 10, pattern = Regex("[a-z ]+")),
        ToolParam.Whole("count", "How many", min = 1, max = 50, required = false),
        ToolParam.Flag("loud", "Be loud", required = false),
        ToolParam.Choice("stream", "Which stream", listOf("music", "ring"), required = false),
    ),
    baseRisk = RiskLevel.LOW,
    requiredCapabilities = emptySet(),
    timeout = Duration.ofSeconds(5),
    idempotent = true,
    sideEffect = SideEffect.NONE,
)

class RegistryAndValidationTest {
    private val validator = ArgumentValidator()

    private fun check(vararg args: Pair<String, Any?>) = validator.validate(SPEC, mapOf(*args))

    private fun message(result: AppResult<ValidatedArgs>) = (result.errorOrNull() as AppError.InvalidArgument).message

    @Test
    fun registryRejectsDuplicateNames() {
        val error = runCatching { ToolRegistry(listOf(SpyTool("a"), SpyTool("a"))) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException && "a" in error.message.orEmpty())
    }

    @Test
    fun registryFindsAndFiltersByAccess() {
        val registry = ToolRegistry(listOf(SpyTool("b"), SpyTool("a"), SpyTool("c")))
        assertEquals("a", registry.find("a")?.name)
        assertNull(registry.find("zzz"))
        assertEquals(listOf("a", "b", "c"), registry.all().map { it.name })
        assertEquals(listOf("a", "c"), registry.forAccess(ToolAccess.Only(setOf("c", "a", "x"))).map { it.name })
        assertTrue(registry.forAccess(ToolAccess.Only(emptySet())).isEmpty())
    }

    @Test
    fun validArgumentsPassAndOptionalOnesMayBeOmitted() {
        val args = check("query" to "find it").getOrNull()!!
        assertEquals("find it", args.string("query"))
        assertNull(args.intOrNull("count"))
    }

    @Test
    fun missingRequiredArgumentIsRejected() {
        assertTrue("query" in message(check("count" to 3)))
    }

    @Test
    fun unknownArgumentsAreRejected() {
        assertTrue("surprise" in message(check("query" to "a", "surprise" to 1)))
    }

    @Test
    fun textMustBeTextNotANumber() {
        assertTrue("text" in message(check("query" to 5)))
    }

    @Test
    fun textLengthAndPatternAreEnforced() {
        assertTrue("longer" in message(check("query" to "a".repeat(11))))
        assertTrue("format" in message(check("query" to "ABC")))
    }

    @Test
    fun wholeNumbersAreCoercedStrictlyAndRangeChecked() {
        assertEquals(5, check("query" to "a", "count" to 5).getOrNull()!!.int("count"))
        assertEquals(5, check("query" to "a", "count" to 5.0).getOrNull()!!.int("count"))
        assertEquals(5, check("query" to "a", "count" to "5").getOrNull()!!.int("count"))
        assertEquals(5, check("query" to "a", "count" to 5L).getOrNull()!!.int("count"))
        assertTrue("whole" in message(check("query" to "a", "count" to 5.5)))
        assertTrue("whole" in message(check("query" to "a", "count" to "five")))
        assertTrue("between" in message(check("query" to "a", "count" to 0)))
        assertTrue("between" in message(check("query" to "a", "count" to 51)))
    }

    @Test
    fun flagsAcceptBooleansAndTheWordsTrueAndFalse() {
        assertEquals(true, check("query" to "a", "loud" to "TRUE").getOrNull()!!.boolean("loud"))
        assertEquals(false, check("query" to "a", "loud" to false).getOrNull()!!.boolean("loud"))
        assertTrue("true or false" in message(check("query" to "a", "loud" to "yes")))
    }

    @Test
    fun choicesAreMatchedIgnoringCaseAndNormalised() {
        assertEquals("music", check("query" to "a", "stream" to " MUSIC ").getOrNull()!!.string("stream"))
        assertTrue("one of" in message(check("query" to "a", "stream" to "bass")))
    }

    @Test
    fun theSchemaListsTypesBoundsRequiredAndForbidsExtraProperties() {
        val schema = JsonSchemaGenerator.schemaOf(SpyTool("t", SPEC)).toString()
        assertEquals(
            "{\"title\":\"t\",\"description\":\"A tool that counts its executions\",\"type\":\"object\"," +
                "\"additionalProperties\":false,\"properties\":{" +
                "\"query\":{\"description\":\"What to find\",\"type\":\"string\",\"maxLength\":10," +
                "\"pattern\":\"[a-z ]+\"}," +
                "\"count\":{\"description\":\"How many\",\"type\":\"integer\",\"minimum\":1,\"maximum\":50}," +
                "\"loud\":{\"description\":\"Be loud\",\"type\":\"boolean\"}," +
                "\"stream\":{\"description\":\"Which stream\",\"type\":\"string\",\"enum\":[\"music\",\"ring\"]}}," +
                "\"required\":[\"query\"]}",
            schema,
        )
    }

    @Test
    fun errorsMapToTheMatchingToolResults() {
        fun code(error: AppError) = (ToolResultMapper.fromError(error) as ToolResult.Failure).code
        assertEquals(ToolErrorCode.INVALID_ARGS, code(AppError.InvalidArgument("x")))
        assertEquals(ToolErrorCode.PERMISSION_REQUIRED, code(AppError.PermissionRequired("x")))
        assertEquals(ToolErrorCode.CAPABILITY_UNAVAILABLE, code(AppError.Unavailable("x")))
        assertEquals(ToolErrorCode.APPROVAL_REQUIRED, code(AppError.ApprovalRequired("x")))
        assertEquals(ToolErrorCode.TIMEOUT, code(AppError.Timeout(5)))
        assertEquals(ToolErrorCode.EXECUTION_FAILED, code(AppError.Unknown("x")))
        assertTrue(ToolResultMapper.fromError(AppError.Blocked("no")) is ToolResult.Denied)
    }

    @Test
    fun jsonTextIsParsedAndPlainTextIsKept() {
        val parsed = ToolResultMapper.fromJsonText(AppResult.Success("{\"a\":1}")) as ToolResult.Success
        assertEquals("{\"a\":1}", parsed.data.toString())
        val plain = ToolResultMapper.fromJsonText(AppResult.Success("not json {")) as ToolResult.Success
        assertEquals("\"not json {\"", plain.data.toString())
        val ok = ToolResultMapper.fromUnit(AppResult.Success(Unit)) as ToolResult.Success
        assertEquals("{\"ok\":true}", ok.data.toString())
    }

    @Test
    fun summariesQuoteAndShortenLongValues() {
        val long = "x".repeat(200)
        assertEquals("\"" + "x".repeat(80) + "...\"", ToolSummaryFormatter.quoted(long))
        val args = check("query" to "abc").getOrNull()!!
        assertEquals("spy(query = abc)", ToolSummaryFormatter.generic("spy", args))
    }
}
