package com.revon.revonrestaurantpartner

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import java.util.UUID

/** Callables from backend/src/menuInventory.ts. The server authorizes every request. */
object MenuApi {
    private val restaurantIdPattern = Regex("^[A-Za-z0-9_-]{1,100}$")

    fun validRestaurantId(id: String): Boolean = restaurantIdPattern.matches(id)

    /** One ID per user action; reusing it on a retry makes the action safe to repeat. */
    fun newRequestId(): String = UUID.randomUUID().toString()

    fun call(name: String, data: Map<String, Any?>): Task<Map<*, *>> =
        FirebaseFunctions.getInstance("asia-south1").getHttpsCallable(name).call(data)
            .onSuccessTask { result ->
                val response = result.data as? Map<*, *>
                if (response?.get("success") != true) {
                    throw IllegalStateException("Unexpected server response. Please try again.")
                }
                Tasks.forResult(response)
            }

    fun isAccessError(error: Exception): Boolean =
        (error as? FirebaseFunctionsException)?.code.let {
            it == FirebaseFunctionsException.Code.PERMISSION_DENIED ||
                it == FirebaseFunctionsException.Code.UNAUTHENTICATED
        }

    /** False when the server refused the request itself, so repeating it cannot help. */
    fun canRetry(error: Exception): Boolean = (error as? FirebaseFunctionsException)?.code !in setOf(
        FirebaseFunctionsException.Code.FAILED_PRECONDITION,
        FirebaseFunctionsException.Code.INVALID_ARGUMENT,
        FirebaseFunctionsException.Code.PERMISSION_DENIED,
        FirebaseFunctionsException.Code.UNAUTHENTICATED,
        FirebaseFunctionsException.Code.NOT_FOUND
    )

    fun message(error: Exception): String {
        val text = error.message.orEmpty()
        val code = (error as? FirebaseFunctionsException)?.code
        return when {
            // A function that is not deployed answers with the bare status name.
            code == FirebaseFunctionsException.Code.NOT_FOUND && text == "NOT_FOUND" ->
                "The menu service is not available on the server yet."
            code == FirebaseFunctionsException.Code.INTERNAL ||
                code == FirebaseFunctionsException.Code.UNAVAILABLE ||
                code == FirebaseFunctionsException.Code.DEADLINE_EXCEEDED ->
                "Could not reach the server. Check your connection and try again."
            text.isBlank() -> "Something went wrong. Please try again."
            else -> text
        }
    }
}
