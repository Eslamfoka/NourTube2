package com.nourtube.app.core.common

data class AppError(val message: String, val cause: Throwable? = null)
