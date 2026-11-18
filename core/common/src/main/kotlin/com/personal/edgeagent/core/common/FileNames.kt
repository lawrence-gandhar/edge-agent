package com.personal.edgeagent.core.common

private val UNSAFE_NAME_CHARS = Regex("[^A-Za-z0-9._-]")

/** A name that is safe as one file or folder name: no path parts, only letters, digits, dot, dash and underscore. */
fun safeFileName(name: String): String = name.substringAfterLast('/').replace(UNSAFE_NAME_CHARS, "_")
