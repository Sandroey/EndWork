package com.example.mpfor200.agent.task

internal sealed interface TaskDecode {
    data class Valid(val task: PhotoTask) : TaskDecode
    data class Invalid(val reason: String) : TaskDecode
    data object Legacy : TaskDecode
}

/** G01 d52741d task-only codec. A malformed v1 shape never downgrades to legacy. */
internal object PhotoTaskCodec {
    private val required = setOf("schema_version","task_id","revision","goal","priorities","protect","policy","allowed_tools")
    private val optional = setOf("capture","observations")
    private val markers = (required - "allowed_tools") + optional

    fun decode(json: String): TaskDecode = try {
        val m = StrictTaskJson.parse(json)
        if ("schema_version" !in m) {
            if (m.keys.any { it in markers }) TaskDecode.Invalid("ambiguous_legacy") else TaskDecode.Legacy
        } else {
            TaskDecode.Valid(fromMap(m))
        }
    } catch (e: TaskJsonError) {
        TaskDecode.Invalid(e.code)
    } catch (_: Exception) {
        TaskDecode.Invalid("schema_invalid")
    }

    fun encode(task: PhotoTask): String = StrictTaskJson.encode(toMap(task))
    internal fun fromMap(m: Map<String, Any?>): PhotoTask {
        val schemaVersion = try { taskInt(m["schema_version"]) } catch (_: TaskJsonError) { throw TaskJsonError("unsupported_schema") }
        taskJsonRequire(schemaVersion == 1, "unsupported_schema")
        m.taskKeys(required, optional)
        val goal = taskString(m["goal"])
        val priorities = m.taskStrings("priorities")
        val protect = m.taskStrings("protect")
        val tools = m.taskStrings("allowed_tools")
        taskJsonRequire(goal in PhotoTaskV1.goals, "unknown_goal")
        taskJsonRequire(priorities.all { it in PhotoTaskV1.priorities }, "unknown_priority")
        taskJsonRequire(protect.all { it in PhotoTaskV1.protections }, "unknown_protection")
        taskJsonRequire(tools.all { it in PhotoTaskV1.tools }, "unknown_tool")
        val p = taskObject(m["policy"])
        p.taskKeys(setOf("network","generative_edit","destination","publish_approved"))
        val network = NetworkPermission.entries.firstOrNull { it.wire == taskString(p["network"]) } ?: throw TaskJsonError("schema_invalid")
        val destination = TaskDestination.entries.firstOrNull { it.wire == taskString(p["destination"]) } ?: throw TaskJsonError("schema_invalid")
        val generative = taskBool(p["generative_edit"])
        val approved = taskBool(p["publish_approved"])
        val policy = try { TaskPolicy(network, generative, destination, approved) }
            catch (_: IllegalArgumentException) { throw TaskJsonError("policy_conflict") }
        val capture = if ("capture" in m) taskObject(m["capture"]).let {
            it.taskKeys(emptySet(),setOf("preferred_mode","manual_override"))
            TaskCapture(if ("preferred_mode" in it) taskString(it["preferred_mode"]) else null,
                if ("manual_override" in it) taskBool(it["manual_override"]) else null)
        } else null
        val observations = if ("observations" in m) taskObject(m["observations"]).let {
            it.taskKeys(emptySet(),setOf("subject_motion","confidence"))
            TaskObservation(if ("subject_motion" in it) taskString(it["subject_motion"]) else null,
                if ("confidence" in it) taskNumber(it["confidence"]) else null)
        } else null
        return PhotoTask(taskString(m["task_id"]),taskInt(m["revision"]),goal,priorities,protect,policy,tools,capture,observations)
    }
    internal fun toMap(task: PhotoTask): Map<String, Any?> = linkedMapOf<String, Any?>(
        "schema_version" to 1, "task_id" to task.taskId, "revision" to task.revision,
        "goal" to task.goal, "priorities" to task.priorities, "protect" to task.protect,
        "policy" to mapOf("network" to task.policy.network.wire,"generative_edit" to task.policy.generativeEdit,
            "destination" to task.policy.destination.wire,"publish_approved" to task.policy.publishApproved),
        "allowed_tools" to task.allowedTools
    ).also { map ->
        task.capture?.let { c -> map["capture"] = mapOf("preferred_mode" to c.preferredMode,"manual_override" to c.manualOverride).filterValues { it != null } }
        task.observations?.let { o -> map["observations"] = mapOf("subject_motion" to o.subjectMotion,"confidence" to o.confidence).filterValues { it != null } }
    }
}
