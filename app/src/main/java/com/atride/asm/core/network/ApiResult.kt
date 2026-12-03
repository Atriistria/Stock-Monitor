package com.atride.asm.core.network

sealed interface ApiResult<out T> {
    data class Success<out T>(val data: T) : ApiResult<T>
    data class Error(val exception: Throwable, val message: String = exception.localizedMessage ?: "Unknown error") : ApiResult<Nothing>
    data object Loading : ApiResult<Nothing>
}

inline fun <T> ApiResult<T>.onSuccess(action: (value: T) -> Unit): ApiResult<T> {
    if (this is ApiResult.Success) action(data)
    return this
}

inline fun <T> ApiResult<T>.onError(action: (exception: Throwable, message: String) -> Unit): ApiResult<T> {
    if (this is ApiResult.Error) action(exception, message)
    return this
}
