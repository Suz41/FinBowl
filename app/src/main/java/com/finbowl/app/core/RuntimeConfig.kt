package com.finbowl.app.core

/**
 * Immutable application-wide runtime and deployment configuration.
 */
data class RuntimeConfig(
    val appVersionName: String = "1.0.0-beta.1",
    val appVersionCode: Int = 100001,
    val isArm64Supported: Boolean = true,
    val defaultJellyfinPort: Int = 8096,
    val maxConcurrentServiceStarts: Int = 1,
    val healthCheckTimeoutMs: Int = 3000
)
