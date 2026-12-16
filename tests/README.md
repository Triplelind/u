<!-- coderabbit-ai-generated:v1 -->

# Client checks

- `./gradlew build` runs the standalone regressions. Use `./gradlew regressionChecks` to run them without packaging the client. Each executable test runs in its own JVM so Minecraft bootstrap state cannot leak between tests.
- `./gradlew runGuiRegression` opens a disposable Minecraft client in `build/gui-regression`, runs the panel, scrolling, and pointer checks, then closes it. It needs a display and a working graphics backend. The GUI fixture is separate from the headless build.
