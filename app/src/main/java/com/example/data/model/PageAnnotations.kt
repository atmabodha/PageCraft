package com.example.data.model

import org.json.JSONArray
import org.json.JSONObject

enum class MarkupKind {
    HIGHLIGHT,
    PEN,
    REDACT,
    SIGNATURE,
    STAMP
}

data class NormalizedPoint(val x: Float, val y: Float)

data class StrokeAnnotation(
    val isHighlighter: Boolean,
    val colorArgb: Int,
    val widthNorm: Float,
    val points: List<NormalizedPoint>
)

data class RedactionRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class OverlayStamp(
    val id: String,
    val isSignature: Boolean,
    val imagePath: String? = null,
    val labelText: String? = null,
    val colorArgb: Int = 0xFF162B4D.toInt(),
    val centerX: Float = 0.5f,
    val centerY: Float = 0.78f,
    val widthNorm: Float = 0.34f,
    val heightNorm: Float = 0.12f
)

data class PageAnnotations(
    val strokes: List<StrokeAnnotation> = emptyList(),
    val redactions: List<RedactionRect> = emptyList(),
    val overlays: List<OverlayStamp> = emptyList()
) {
    val isEmpty: Boolean
        get() = strokes.isEmpty() && redactions.isEmpty() && overlays.isEmpty()

    val totalCount: Int
        get() = strokes.size + redactions.size + overlays.size

    fun toJsonString(): String {
        if (isEmpty) return ""
        val root = JSONObject()

        val strokesArr = JSONArray()
        strokes.forEach { stroke ->
            val obj = JSONObject()
            obj.put("h", stroke.isHighlighter)
            obj.put("c", stroke.colorArgb)
            obj.put("w", stroke.widthNorm.toDouble())
            val ptsArr = JSONArray()
            stroke.points.forEach { p ->
                ptsArr.put(p.x.toDouble())
                ptsArr.put(p.y.toDouble())
            }
            obj.put("p", ptsArr)
            strokesArr.put(obj)
        }
        root.put("strokes", strokesArr)

        val redactsArr = JSONArray()
        redactions.forEach { r ->
            val obj = JSONObject()
            obj.put("l", r.left.toDouble())
            obj.put("t", r.top.toDouble())
            obj.put("r", r.right.toDouble())
            obj.put("b", r.bottom.toDouble())
            redactsArr.put(obj)
        }
        root.put("redactions", redactsArr)

        val overlaysArr = JSONArray()
        overlays.forEach { o ->
            val obj = JSONObject()
            obj.put("id", o.id)
            obj.put("sig", o.isSignature)
            if (o.imagePath != null) obj.put("path", o.imagePath)
            if (o.labelText != null) obj.put("text", o.labelText)
            obj.put("c", o.colorArgb)
            obj.put("cx", o.centerX.toDouble())
            obj.put("cy", o.centerY.toDouble())
            obj.put("wn", o.widthNorm.toDouble())
            obj.put("hn", o.heightNorm.toDouble())
            overlaysArr.put(obj)
        }
        root.put("overlays", overlaysArr)
        return root.toString()
    }

    fun cacheKey(): String = if (isEmpty) "NO_ANN" else toJsonString().hashCode().toString()

    companion object {
        val EMPTY = PageAnnotations()

        fun fromJsonString(raw: String?): PageAnnotations {
            if (raw.isNullOrBlank()) return EMPTY
            return try {
                val root = JSONObject(raw)
                val strokes = buildList {
                    val arr = root.optJSONArray("strokes") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val ptsArr = o.optJSONArray("p") ?: JSONArray()
                        val pts = ArrayList<NormalizedPoint>(ptsArr.length() / 2)
                        var j = 0
                        while (j + 1 < ptsArr.length()) {
                            pts.add(
                                NormalizedPoint(
                                    x = ptsArr.getDouble(j).toFloat(),
                                    y = ptsArr.getDouble(j + 1).toFloat()
                                )
                            )
                            j += 2
                        }
                        if (pts.isNotEmpty()) {
                            add(
                                StrokeAnnotation(
                                    isHighlighter = o.optBoolean("h", false),
                                    colorArgb = o.optInt("c", 0xFFFFEB3B.toInt()),
                                    widthNorm = o.optDouble("w", 0.015).toFloat(),
                                    points = pts
                                )
                            )
                        }
                    }
                }
                val redactions = buildList {
                    val arr = root.optJSONArray("redactions") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            RedactionRect(
                                left = o.optDouble("l", 0.0).toFloat(),
                                top = o.optDouble("t", 0.0).toFloat(),
                                right = o.optDouble("r", 0.0).toFloat(),
                                bottom = o.optDouble("b", 0.0).toFloat()
                            )
                        )
                    }
                }
                val overlays = buildList {
                    val arr = root.optJSONArray("overlays") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            OverlayStamp(
                                id = o.optString("id", "ov_$i"),
                                isSignature = o.optBoolean("sig", false),
                                imagePath = if (o.has("path")) o.optString("path") else null,
                                labelText = if (o.has("text")) o.optString("text") else null,
                                colorArgb = o.optInt("c", 0xFF162B4D.toInt()),
                                centerX = o.optDouble("cx", 0.5).toFloat(),
                                centerY = o.optDouble("cy", 0.78).toFloat(),
                                widthNorm = o.optDouble("wn", 0.34).toFloat(),
                                heightNorm = o.optDouble("hn", 0.12).toFloat()
                            )
                        )
                    }
                }
                PageAnnotations(strokes = strokes, redactions = redactions, overlays = overlays)
            } catch (_: Exception) {
                EMPTY
            }
        }
    }
}
