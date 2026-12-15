package com.example.data.local

import androidx.room.TypeConverter
import com.example.data.model.ChatImageAttachment
import com.example.data.model.CodeSnippet
import com.example.data.model.ImageAttachmentStatus
import org.json.JSONArray
import org.json.JSONObject

class Converters {

    @TypeConverter
    fun fromStringList(list: List<String>?): String {
        if (list == null) return "[]"
        val array = JSONArray()
        list.forEach { array.put(it) }
        return array.toString()
    }

    @TypeConverter
    fun toStringList(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        val list = mutableListOf<String>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                list.add(array.getString(i))
            }
        } catch (_: Exception) {}
        return list
    }

    @TypeConverter
    fun fromCodeSnippetList(list: List<CodeSnippet>?): String {
        if (list == null) return "[]"
        val array = JSONArray()
        list.forEach { item ->
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("language", item.language)
            obj.put("code", item.code)
            array.put(obj)
        }
        return array.toString()
    }

    @TypeConverter
    fun toCodeSnippetList(json: String?): List<CodeSnippet> {
        if (json.isNullOrBlank()) return emptyList()
        val list = mutableListOf<CodeSnippet>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    CodeSnippet(
                        id = obj.optString("id"),
                        language = obj.optString("language", "plaintext"),
                        code = obj.optString("code", "")
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    fun fromImageAttachmentList(list: List<ChatImageAttachment>?): String {
        if (list == null) return "[]"
        val array = JSONArray()
        list.forEach { item ->
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("remoteUrl", item.remoteUrl ?: JSONObject.NULL)
            obj.put("localPath", item.localPath ?: JSONObject.NULL)
            obj.put("altText", item.altText)
            obj.put("status", item.status.name)
            array.put(obj)
        }
        return array.toString()
    }

    fun toImageAttachmentList(json: String?): List<ChatImageAttachment> {
        if (json.isNullOrBlank()) return emptyList()
        val list = mutableListOf<ChatImageAttachment>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val status = try {
                    ImageAttachmentStatus.valueOf(obj.optString("status"))
                } catch (_: Exception) {
                    ImageAttachmentStatus.PENDING
                }
                list.add(
                    ChatImageAttachment(
                        id = obj.optString("id"),
                        remoteUrl = if (obj.isNull("remoteUrl")) null else obj.optString("remoteUrl"),
                        localPath = if (obj.isNull("localPath")) null else obj.optString("localPath"),
                        altText = obj.optString("altText", ""),
                        status = status
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }
}
