package com.smartfitness.app.data.model

import java.time.Instant

abstract class BaseEntity {
    abstract val id: Int
    abstract val createdAt: String

    abstract fun validateEntity(): Boolean

    companion object {
        fun nowIso(): String = Instant.now().toString()
    }
}