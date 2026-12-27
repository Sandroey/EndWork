package com.example.mpfor200.agent.task

/** Internal format, never sent as a G01 request. Private owner and history stay here. */
internal object PhotoTaskRecordCodec {
    private val keys = setOf("store_version","owner_id","task","generation","phase","shot_id","run_id",
        "selected_version_id","versions","local_history","approval","receipts","claims","events")
    fun encode(record: PhotoTaskRecord): String = StrictTaskJson.encode(
        mapOf("store_version" to 2,"owner_id" to record.ownerId,"task" to PhotoTaskCodec.toMap(record.task),
            "generation" to record.generation,"phase" to record.phase.name,"shot_id" to record.shotId,
            "run_id" to record.runId,"selected_version_id" to record.selectedVersionId,
            "versions" to record.versions.map { v -> mapOf("revision" to v.revision,"shot_id" to v.shotId,
                "run_id" to v.runId,"version_id" to v.versionId,"parent_version_id" to v.parentVersionId,"artifact" to v.artifact?.let(::artifactMap)) },
            "local_history" to record.history.forTaskDisplay(),
            "approval" to record.approval?.let { mapOf("binding" to bindingMap(it.binding),"claimed" to it.claimed,"pending_gallery_uri" to it.pendingGalleryUri) },
            "receipts" to record.receipts.map { mapOf("binding" to bindingMap(it.binding),"receipt_id" to it.receiptId,"file_readable" to it.fileReadable,"gallery_uri" to it.galleryUri) },
            "claims" to record.claims.map(::bindingMap),
            "events" to record.events.map { e -> mapOf("event_id" to e.eventId,"seq" to e.seq,"revision" to e.revision,
                "type" to e.type,"version_id" to e.versionId) })
    )
    fun decode(text: String): PhotoTaskRecord {
        val m = StrictTaskJson.parse(text)
        m.taskKeys(keys)
        val storeVersion = taskInt(m["store_version"])
        taskJsonRequire(storeVersion in setOf(1,2), "unsupported_store_version")
        val v2 = storeVersion == 2
        val versions = taskList(m["versions"]).map { item ->
            val v = taskObject(item)
            v.taskKeys(setOf("revision","shot_id","run_id","version_id","parent_version_id") + if (v2) setOf("artifact") else emptySet())
            TaskVersion(taskInt(v["revision"]),taskString(v["shot_id"]),taskString(v["run_id"]),taskString(v["version_id"]),nullableString(v["parent_version_id"]),v["artifact"]?.let(::readArtifact))
        }
        val approval = m["approval"]?.let { item ->
            val a = taskObject(item)
            a.taskKeys(setOf("binding","claimed") + if (v2) setOf("pending_gallery_uri") else emptySet())
            LocalSaveApproval(readBinding(a["binding"]),taskBool(a["claimed"]),nullableString(a["pending_gallery_uri"]))
        }
        val receipts = taskList(m["receipts"]).map { item ->
            val r = taskObject(item)
            r.taskKeys(setOf("binding","receipt_id","file_readable") + if (v2) setOf("gallery_uri") else emptySet())
            LocalSaveReceipt(readBinding(r["binding"]),taskString(r["receipt_id"]),taskBool(r["file_readable"]),nullableString(r["gallery_uri"]))
        }
        val events = taskList(m["events"]).map { item ->
            val e = taskObject(item)
            e.taskKeys(setOf("event_id","seq","revision","type","version_id"))
            LocalTaskEvent(taskString(e["event_id"]),taskLong(e["seq"]),taskInt(e["revision"]),taskString(e["type"]),nullableString(e["version_id"]))
        }
        return PhotoTaskRecord(taskString(m["owner_id"]),PhotoTaskCodec.fromMap(taskObject(m["task"])),taskLong(m["generation"]),
            TaskPhase.valueOf(taskString(m["phase"])),nullableString(m["shot_id"]),nullableString(m["run_id"]),nullableString(m["selected_version_id"]),
            versions,LocalTaskHistory(m.taskStrings("local_history")),approval,receipts,taskList(m["claims"]).map(::readBinding),events)
    }
    private fun artifactMap(a: TaskImageArtifact): Map<String, Any?> = mapOf(
        "artifact_id" to a.artifactId,"byte_count" to a.byteCount,"sha256" to a.sha256,
        "width" to a.width,"height" to a.height,"mime_type" to a.mimeType)
    private fun readArtifact(value: Any?): TaskImageArtifact {
        val a = taskObject(value)
        a.taskKeys(setOf("artifact_id","byte_count","sha256","width","height","mime_type"))
        return TaskImageArtifact(taskString(a["artifact_id"]),taskLong(a["byte_count"]),taskString(a["sha256"]),
            taskInt(a["width"]),taskInt(a["height"]),taskString(a["mime_type"]))
    }
    private fun nullableString(v: Any?): String? = if (v == null) null else taskString(v)
    private fun bindingMap(b: SaveBinding): Map<String, Any?> = mapOf(
        "owner_id" to b.ownerId,"task_id" to b.ref.taskId,"revision" to b.ref.revision,
        "version_id" to b.versionId,"action_id" to b.actionId,"approval_id" to b.approvalId)
    private fun readBinding(value: Any?): SaveBinding {
        val b = taskObject(value)
        b.taskKeys(setOf("owner_id","task_id","revision","version_id","action_id","approval_id"))
        return SaveBinding(taskString(b["owner_id"]),TaskRef(taskString(b["task_id"]),taskInt(b["revision"])),
            taskString(b["version_id"]),taskString(b["action_id"]),taskString(b["approval_id"]))
    }
}
