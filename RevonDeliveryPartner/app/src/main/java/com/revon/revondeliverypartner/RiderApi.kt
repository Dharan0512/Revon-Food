package com.revon.revondeliverypartner

import com.google.firebase.functions.FirebaseFunctions
import com.google.android.gms.tasks.Task
import com.google.firebase.functions.HttpsCallableResult

object RiderApi {
    private val functions by lazy { FirebaseFunctions.getInstance("asia-south1") }
    fun call(name: String, data: Map<String, Any> = emptyMap()): Task<HttpsCallableResult> =
        functions.getHttpsCallable(name).call(data)
    fun map(value: Any?): Map<*, *> = value as? Map<*, *> ?: emptyMap<String, Any>()
    fun rows(value: Any?): List<Map<*, *>> = (value as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
    fun str(map: Map<*, *>, key: String): String = map[key]?.toString() ?: ""
}
