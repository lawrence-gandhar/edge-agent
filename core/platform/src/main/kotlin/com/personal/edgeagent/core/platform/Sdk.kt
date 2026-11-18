package com.personal.edgeagent.core.platform

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast

/** The only place that compares API levels (docs/CODING_STANDARDS.md section 5). */
object Sdk {
    /**
     * The annotation tells Android Lint that `if (Sdk.atLeast(X)) { ... }` guards calls that need API X, so the
     * single helper does not defeat the NewApi check.
     */
    @ChecksSdkIntAtLeast(parameter = 0, lambda = -1)
    fun atLeast(level: Int, current: Int = Build.VERSION.SDK_INT): Boolean = current >= level
}
