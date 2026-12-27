package com.example.mpfor200.agent.task

import org.junit.Assert.*
import org.junit.Test

class PhotoTaskCodecTest {
    // Synthetic G01 local_market_valid task, copied from d52741df8b327cf82927f815c77d15ffe3f0c1ee
    private val fixture = """{"schema_version":1,"task_id":"demo_market_001","revision":1,"goal":"portrait_at_night","priorities":["face_sharpness","preserve_warmth","reduce_noise"],"protect":["sign_text"],"policy":{"network":"deny","generative_edit":false,"destination":"local","publish_approved":false},"capture":{"preferred_mode":"photo","manual_override":false},"allowed_tools":["analyze","denoise","sharpen","apply_filter","auto_filter_local","save_gallery"]}"""
    private fun valid(json: String) = (PhotoTaskCodec.decode(json) as TaskDecode.Valid).task
    private fun reject(json: String, code: String? = null) {
        val result = PhotoTaskCodec.decode(json) as TaskDecode.Invalid
        if (code != null) assertEquals(code,result.reason)
    }

    @Test fun g01TaskRoundTripAndUnknownObservation() {
        val t = valid(fixture)
        assertEquals("demo_market_001",t.taskId)
        assertEquals(listOf("face_sharpness","preserve_warmth","reduce_noise"),t.priorities)
        assertTrue(t.policy.strictLocal)
        val encoded = PhotoTaskCodec.encode(t)
        assertEquals(encoded,PhotoTaskCodec.encode(valid(encoded)))
        assertNull(t.observations)
        val motion = valid(fixture.replace("\"capture\":", "\"observations\":{\"subject_motion\":\"unknown\"},\"capture\":"))
        assertEquals("unknown",motion.observations?.subjectMotion)
        assertNull(motion.observations?.confidence)
    }

    @Test fun explicitEmptyIsValidMissingAndNullRejected() {
        val list = """["analyze","denoise","sharpen","apply_filter","auto_filter_local","save_gallery"]"""
        assertTrue(valid(fixture.replace(list,"[]")).allowedTools.isEmpty())
        reject(fixture.replace(list,"null"))
        reject(fixture.replace(",\"allowed_tools\":$list",""))
    }

    @Test fun invalidVersionAndTypeNeverCoerceOrFallback() {
        listOf("\"1\"","1.0","true","2","null").forEach { reject(fixture.replace("\"schema_version\":1","\"schema_version\":$it"),"unsupported_schema") }
        reject(fixture.replace("\"schema_version\":1,",""),"ambiguous_legacy")
        reject(fixture.replace("\"revision\":1","\"revision\":\"1\""))
        reject(fixture.replace("\"revision\":1","\"revision\":1.0"))
        reject(fixture.replace("\"generative_edit\":false","\"generative_edit\":\"false\""))
        assertEquals(TaskDecode.Legacy,PhotoTaskCodec.decode("""{"intent":"legacy","allowed_tools":null}"""))
    }

    @Test fun duplicateUnknownAndConflictRejected() {
        reject(fixture.replace("\"revision\":1","\"revision\":1,\"revision\":2"),"duplicate_field")
        reject(fixture.replace("\"network\":\"deny\"","\"network\":\"deny\",\"override\":true"))
        reject(fixture.replace("\"analyze\"","\"auto_filter\""),"unknown_tool")
        reject(fixture.replace("\"sign_text\"","\"passport\""),"unknown_protection")
        reject(fixture.replace("\"generative_edit\":false","\"generative_edit\":true"),"policy_conflict")
        reject(fixture.replace("\"destination\":\"local\"","\"destination\":\"community\""),"policy_conflict")
        reject(fixture.replace("\"publish_approved\":false","\"publish_approved\":true"),"policy_conflict")
        reject(fixture.dropLast(1)+",\"owner_id\":\"fake\"}")
    }

    @Test fun legalCloudShapeDoesNotGainM1ExecutionAuthority() {
        val t = valid(fixture.replace("\"network\":\"deny\"","\"network\":\"allow\""))
        assertFalse(t.policy.strictLocal)
        try { PhotoTaskRecord("local_owner",t); fail("cloud execution not enabled") } catch (_: IllegalArgumentException) {}
    }
}
