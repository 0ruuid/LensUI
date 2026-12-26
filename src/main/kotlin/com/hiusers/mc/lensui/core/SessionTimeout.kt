package com.hiusers.mc.lensui.core

internal data class SessionTimeout(val idleSeconds: Int = 180, val maxSeconds: Int = 1800) {
    init {
        require(maxSeconds in 15..7200 && idleSeconds in 0..maxSeconds) {
            "session.idle-seconds must be 0..max-seconds; session.max-seconds must be 15..7200"
        }
    }

    fun expired(age: Int, lastActivity: Int): Boolean =
        age >= maxSeconds * 20 || (idleSeconds > 0 && age - lastActivity >= idleSeconds * 20)
}
