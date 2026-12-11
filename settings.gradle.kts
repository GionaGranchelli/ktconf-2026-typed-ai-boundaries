rootProject.name = "ktconf-2026-typed-ai-boundaries"

include("app")

// The showcase uses the pinned Dashboard 3.0 checkout prepared by scripts/prepare-tramai-07.
includeBuild(providers.gradleProperty("tramaiSource").orElse(".build/tramai-dashboard-3").get())
