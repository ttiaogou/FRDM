package com.freedom.adapters.social.momo.receivedgreetings.sample

import com.freedom.adapters.social.momo.MomoChatSampleDataMapper
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiPageInspection
import org.json.JSONArray
import org.json.JSONObject

/** Received-greetings-only sample projection; preserves the existing JSON field order and values. */
internal object MomoReceivedGreetingsSampleMapper {
    fun sayHiInspectionJson(inspection: MomoSayHiPageInspection): JSONObject {
        val rows = JSONArray().apply {
            inspection.listRows.forEach { row ->
                put(JSONObject()
                    .put("rowPath", JSONArray(row.rowPath))
                    .put("bounds", MomoChatSampleDataMapper.rectJson(row.bounds))
                    .put("displayName", MomoChatSampleDataMapper.evidenceJson(row.displayName))
                    .put("age", MomoChatSampleDataMapper.evidenceJson(row.age))
                    .put("gender", MomoChatSampleDataMapper.evidenceJson(row.gender))
                    .put("distanceText", MomoChatSampleDataMapper.evidenceJson(row.distanceText))
                    .put("distanceKm", MomoChatSampleDataMapper.evidenceJson(row.distanceKm))
                    .put("online", MomoChatSampleDataMapper.evidenceJson(row.online))
                    .put("greetingText", MomoChatSampleDataMapper.evidenceJson(row.greetingText))
                    .put("timestampText", MomoChatSampleDataMapper.evidenceJson(row.timestampText))
                    .put("unread", MomoChatSampleDataMapper.evidenceJson(row.unread))
                    .put("hasAvatarNode", row.hasAvatarNode)
                    .put("namePath", row.namePath?.childIndices?.let(::JSONArray) ?: JSONObject.NULL)
                    .put("nameBounds", row.nameBounds?.let(MomoChatSampleDataMapper::rectJson) ?: JSONObject.NULL)
                    .put("avatarTapPath", row.avatarTapTarget?.path?.childIndices?.let(::JSONArray) ?: JSONObject.NULL)
                    .put("avatarTapBounds", row.avatarTapTarget?.targetBounds?.let(MomoChatSampleDataMapper::rectJson) ?: JSONObject.NULL)
                    .put("avatarPreferredBounds", row.avatarTapTarget?.preferredBounds?.let(MomoChatSampleDataMapper::rectJson) ?: JSONObject.NULL)
                    .put("rowTapPath", row.rowTapTarget?.path?.childIndices?.let(::JSONArray) ?: JSONObject.NULL)
                    .put("rowTapBounds", row.rowTapTarget?.targetBounds?.let(MomoChatSampleDataMapper::rectJson) ?: JSONObject.NULL)
                    .put("rowPreferredBounds", row.rowTapTarget?.preferredBounds?.let(MomoChatSampleDataMapper::rectJson) ?: JSONObject.NULL))
            }
        }
        val profile = inspection.profile?.let { value ->
            JSONObject()
                .put("displayName", MomoChatSampleDataMapper.evidenceJson(value.displayName))
                .put("age", MomoChatSampleDataMapper.evidenceJson(value.age))
                .put("gender", MomoChatSampleDataMapper.evidenceJson(value.gender))
                .put("distanceKm", MomoChatSampleDataMapper.evidenceJson(value.distanceKm))
                .put("online", MomoChatSampleDataMapper.evidenceJson(value.online))
                .put("biography", MomoChatSampleDataMapper.evidenceJson(value.biography))
                .put("otherVisibleText", JSONArray(value.otherVisibleText))
                .put("nodeTextFields", JSONObject().apply {
                    value.nodeTextFields.forEach { (viewId, field) ->
                        put(viewId, JSONObject()
                            .put("candidateCount", field.candidateCount)
                            .put("evidence", MomoChatSampleDataMapper.evidenceJson(field.evidence)))
                    }
                })
        } ?: JSONObject.NULL

        return JSONObject()
            .put("activityClass", inspection.activityClass)
            .put("pageKind", inspection.kind.name)
            .put("nodeCount", inspection.nodeCount)
            .put("visibleNodeCount", inspection.visibleNodeCount)
            .put("containerFound", inspection.containerFound)
            .put("containerNodeCount", inspection.containerNodeCount)
            .put("textNodeCount", inspection.textNodeCount)
            .put("containerMatchCount", inspection.containerMatchCount)
            .put("containerMatchCountExact", inspection.containerMatchCountExact)
            .put("containerAmbiguous", inspection.containerAmbiguous)
            .put("containerResolutionStrategy", inspection.containerResolutionStrategy)
            .put("queryBudgetExceeded", inspection.queryBudgetExceeded)
            .put("queryVisitedNodeCount", inspection.queryVisitedNodeCount)
            .put("queryElapsedMs", inspection.queryElapsedMs)
            .put("queryStopReason", inspection.queryStopReason ?: JSONObject.NULL)
            .put("truncated", inspection.truncated)
            .put("diagnostic", inspection.diagnostic)
            .put("excludedRecommendationCardCount", inspection.excludedRecommendationCardCount)
            .put("listRows", rows)
            .put("profile", profile)
    }
}
