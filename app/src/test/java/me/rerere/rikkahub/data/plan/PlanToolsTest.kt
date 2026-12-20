package me.rerere.rikkahub.data.plan

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanToolsTest {

    private fun step(step: String, status: String) = buildJsonObject {
        put("step", step)
        put("status", status)
    }

    private fun plan(vararg steps: JsonObject) = buildJsonObject {
        put("plan", JsonArray(steps.toList()))
    }

    private fun resultMap(result: List<me.rerere.ai.ui.UIMessagePart>): JsonObject =
        Json.parseToJsonElement(
            (result.single() as me.rerere.ai.ui.UIMessagePart.Text).text
        ).jsonObject

    @Test
    fun `更新计划返回 total completed in_progress 和 message`() = runBlocking {
        val key = "plan-tools-test-update"
        val result = updatePlanTool(key).execute(
            plan(
                step("读代码", "completed"),
                step("改代码", "in_progress"),
                step("跑测试", "pending"),
            )
        )
        val json = resultMap(result)

        assertEquals(true, json["ok"]?.jsonPrimitive?.contentOrNull?.toBoolean())
        assertEquals("3", json["total"]?.jsonPrimitive?.contentOrNull)
        assertEquals("1", json["completed"]?.jsonPrimitive?.contentOrNull)
        assertEquals("改代码", json["in_progress"]?.jsonPrimitive?.contentOrNull)
        assertEquals("任务列表已更新，用户可在输入栏上方看到", json["message"]?.jsonPrimitive?.contentOrNull)
        assertEquals(3, PlanStore.latest(key).steps.size)
    }

    @Test
    fun `空数组是清空计划`() = runBlocking {
        val key = "plan-tools-test-clear"
        updatePlanTool(key).execute(plan(step("一步", "pending")))
        assertEquals(1, PlanStore.latest(key).steps.size)

        val result = updatePlanTool(key).execute(
            buildJsonObject { put("plan", JsonArray(emptyList())) }
        )
        val json = resultMap(result)

        assertEquals(true, json["ok"]?.jsonPrimitive?.contentOrNull?.toBoolean())
        assertEquals("0", json["total"]?.jsonPrimitive?.contentOrNull)
        assertEquals("任务列表已清除", json["message"]?.jsonPrimitive?.contentOrNull)
        assertTrue(PlanStore.latest(key).isEmpty)
    }

    @Test
    fun `清空全部会收掉所有会话的计划`() = runBlocking {
        val keyA = "plan-tools-test-clear-all-a"
        val keyB = "plan-tools-test-clear-all-b"
        updatePlanTool(keyA).execute(plan(step("甲", "pending")))
        updatePlanTool(keyB).execute(plan(step("乙", "in_progress")))
        assertEquals(1, PlanStore.latest(keyA).steps.size)
        assertEquals(1, PlanStore.latest(keyB).steps.size)

        PlanStore.clearAll()

        assertTrue(PlanStore.latest(keyA).isEmpty)
        assertTrue(PlanStore.latest(keyB).isEmpty)
    }

    @Test
    fun `超过十二步仍然拒绝`() = runBlocking {
        val key = "plan-tools-test-limit"
        val tooMany = buildJsonArray {
            repeat(PlanToolCatalog.MAX_STEPS + 1) { add(step("步骤 $it", "pending")) }
        }
        val result = updatePlanTool(key).execute(buildJsonObject { put("plan", tooMany) })
        val json = resultMap(result)

        assertEquals("false", json["ok"]?.jsonPrimitive?.contentOrNull)
        assertEquals(PlanToolCatalog.ERR_TOO_MANY_STEPS, json["error"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun `两条 in_progress 仍然拒绝`() {
        val parsed = parseAndValidate(
            plan(
                step("一", "in_progress"),
                step("二", "in_progress"),
            )
        )
        assertTrue(parsed is PlanParseResult.Failure)
        assertEquals(PlanToolCatalog.ERR_TOO_MANY_IN_PROGRESS, (parsed as PlanParseResult.Failure).code)
    }
}
