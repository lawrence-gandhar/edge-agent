// Convention plugin: static analysis enforcing docs/CODING_STANDARDS.md (cognitive complexity <= 10, etc.).
plugins {
    id("dev.detekt")
}

detekt {
    buildUponDefaultConfig.set(true)
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    parallel.set(true)
}
