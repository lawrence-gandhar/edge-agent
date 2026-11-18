package com.personal.edgeagent.core.common

/** Typed failure reasons shared by every module. */
sealed interface AppError {
    val message: String

    data class Unknown(override val message: String, val cause: Throwable? = null) : AppError
    data class Timeout(val millis: Long) : AppError {
        override val message: String get() = "Timed out after $millis ms"
    }
    data class Unavailable(override val message: String) : AppError
    data class PermissionRequired(override val message: String) : AppError
    data class InvalidArgument(override val message: String) : AppError

    /** The action is allowed only after explicit human approval, which was not given. */
    data class ApprovalRequired(override val message: String) : AppError

    /** A shared-state update kept losing races to other writers and gave up after its bounded retries. */
    data class StateContention(override val message: String) : AppError

    /** The action is refused by policy; approval does not unlock it. */
    data class Blocked(override val message: String) : AppError
}

/** The single success/failure wrapper used instead of ad-hoc nullable or boolean returns. */
sealed interface AppResult<out T> {
    data class Success<out T>(val value: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(value))
    is AppResult.Failure -> this
}

/** Chains a dependent step; the first failure short-circuits. */
inline fun <T, R> AppResult<T>.andThen(next: (T) -> AppResult<R>): AppResult<R> = when (this) {
    is AppResult.Success -> next(value)
    is AppResult.Failure -> this
}

inline fun <T, R> AppResult<T>.fold(onSuccess: (T) -> R, onFailure: (AppError) -> R): R = when (this) {
    is AppResult.Success -> onSuccess(value)
    is AppResult.Failure -> onFailure(error)
}

fun <T> AppResult<T>.getOrNull(): T? = (this as? AppResult.Success)?.value

fun <T> AppResult<T>.errorOrNull(): AppError? = (this as? AppResult.Failure)?.error

val AppResult<*>.isSuccess: Boolean get() = this is AppResult.Success

fun failure(error: AppError): AppResult.Failure = AppResult.Failure(error)
