# build-p3-shared: cancelled

- commit: 22cd8ad9c9f5b8442c44c757d6483940db4b01aa
- ref: p3-shared
- run: https://github.com/plentysoftware/plenty-apps/actions/runs/47644633703
- time: 2026-12-06T11:41:26Z

## Errors
```
```
## End of the log
```
To honour the JVM settings for this build a single-use Daemon process will be forked. For more on this, please refer to https://docs.gradle.org/9.8.2/userguide/gradle_daemon.html#sec:disabling_the_daemon in the Gradle documentation.
Daemon will be stopped at the end of the build 
Type-safe project accessors is an incubating feature.

> Configure project :commons
WARNING: The option setting 'android.enableJetifier=true' is deprecated.
The current default is 'false'.
It will be removed in version 10.0 of the Android Gradle plugin.
Add android.sync.suppressAgpWarnings=UNSUPPORTED_PROJECT_OPTION_USE to the gradle.properties file to suppress this warning.

> Task :commons:preBuild UP-TO-DATE
> Task :commons:preReleaseBuild UP-TO-DATE
> Task :commons:checkReleaseAarMetadata
> Task :commons:mergeReleaseJniLibFolders
> Task :commons:mergeReleaseNativeLibs NO-SOURCE
> Task :commons:stripReleaseDebugSymbols NO-SOURCE
> Task :commons:copyReleaseJniLibsProjectAndLocalJars
> Task :commons:extractDeepLinksForAarRelease
> Task :commons:dataBindingMergeDependencyArtifactsRelease
> Task :commons:generateReleaseResources
> Task :commons:packageReleaseResources
> Task :commons:processReleaseNavigationResources
> Task :commons:generateReleaseAssets UP-TO-DATE
> Task :commons:mergeReleaseAssets
> Task :commons:prepareLintJarForPublish
> Task :commons:javaPreCompileRelease
> Task :commons:prepareReleaseArtProfile
> Task :commons:mapReleaseSourceSetPaths
> Task :commons:writeReleaseAarMetadata
> Task :commons:parseReleaseLocalResources

> Task :commons:processReleaseManifest
/home/runner/work/plenty-apps/plenty-apps/commons/src/main/AndroidManifest.xml:63:5-65:31 Warning:
	uses-permission#${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION was tagged at AndroidManifest.xml:63 to remove other declarations but no other declaration present
/home/runner/work/plenty-apps/plenty-apps/commons/src/main/AndroidManifest.xml:68:5-70:31 Warning:
	uses-permission#com.samsung.android.providers.context.permission.WRITE_USE_APP_FEATURE_SURVEY was tagged at AndroidManifest.xml:68 to remove other declarations but no other declaration present
/home/runner/work/plenty-apps/plenty-apps/commons/src/main/AndroidManifest.xml:111:9-114:57 Warning:
	activity#com.journeyapps.barcodescanner.CaptureActivity@android:screenOrientation was tagged at AndroidManifest.xml:111 to replace other declarations but no other declaration present
```
