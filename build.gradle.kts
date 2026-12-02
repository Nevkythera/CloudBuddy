plugins {
    id("com.android.application") version "9.1.0" apply false
    // AGP 9.0 起内置 Kotlin 编译，不再需要 org.jetbrains.kotlin.android；
    // Compose 编译器插件与序列化插件仍需声明。
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10" apply false
}
