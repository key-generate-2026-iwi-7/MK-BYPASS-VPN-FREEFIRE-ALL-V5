BUILD FIX

The uploaded repository had app/build.gradle and the other Gradle modules, but no root settings.gradle.
That caused Gradle to treat the repository as a single root project and fail to resolve :app:assembleDebug.

settings.gradle now declares :app, :tcpdump, :webserver and :sentrystub.
The GitHub Actions workflow can continue to run: ./gradlew :app:assembleDebug

No target application package name has been filled in.
