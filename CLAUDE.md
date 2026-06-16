# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

**localmic** is an Android application built with Kotlin Compose. It's a new project with a basic template structure.

## Project Structure

```
localmic/
├── app/
│   ├── src/
│   │   ├── main/java/com/example/localmic/
│   │   │   ├── MainActivity.kt          # Entry point
│   │   │   └── ui/theme/                # Compose theme
│   │   ├── test/java/                   # Unit tests
│   │   └── androidTest/java/            # Instrumentation tests
│   └── build.gradle.kts
├── settings.gradle.kts                  # Project config, includes :app module
└── build.gradle.kts                     # Top-level build config
```

## Build System

- **Gradle** with Kotlin DSL (`.kts` files)
- Uses **version catalogs** (`libs` extension function)
- Android compile SDK 36, min SDK 24, target SDK 36
- Kotlin Compose for UI

## Common Commands

### Build & Run
```bash
# Build debug APK
./gradlew assembleDebug

# Build release APK (note: optimization disabled in release build type)
./gradlew assembleRelease

# Install debug APK on connected device
./gradlew installDebug

# Run the app
./gradlew runDebug
```

### Tests
```bash
# All unit tests
./gradlew testDebugUnitTest

# All instrumentation tests
./gradlew connectedDebugAndroidTest

# Run a single test class
./gradlew testDebugUnitTest --tests "com.example.localmic.ExampleUnitTest"

# Run a single instrumentation test
./gradlew connectedDebugAndroidTest --tests "com.example.localmic.ExampleInstrumentedTest"
```

### Linting & Formatting
```bash
# Check lint
./gradlew lint

# Check lint for debug variant only
./gradlew lintDebug
```

### Clean
```bash
# Clean build artifacts
./gradlew clean
```

## Architecture

This is a **new project template** with:

1. **MainActivity** - Single activity using Compose, currently displays a `Greeting` composable
2. **ui.theme** - Compose theme with Color, Theme, and Type definitions
3. **Tests** - Basic example unit and instrumentation tests

The project uses **AndroidX libraries** with Compose Material 3 and follows modern Android development patterns with a single-activity architecture.