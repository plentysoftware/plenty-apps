# build-p1-shared-base: failure

- commit: 111b410391502f2b48d6b0cbb6299eee41f11bc3
- ref: p1-shared-base
- run: https://github.com/plentysoftware/plenty-apps/actions/runs/47582714431
- time: 2026-12-05T23:31:06Z

## Errors
```
e: file:///home/runner/work/plenty-apps/plenty-apps/commons/src/main/kotlin/org/plentysoftware/settings/SharedPages.kt:782:121 Return type mismatch: expected 'Unit', actual 'AlertDialog?'.

> Task :commons:compileDebugKotlin FAILED

> Task :commons:compileReleaseKotlin FAILED
--
e: file:///home/runner/work/plenty-apps/plenty-apps/commons/src/main/kotlin/org/plentysoftware/settings/SharedPages.kt:782:121 Return type mismatch: expected 'Unit', actual 'AlertDialog?'.
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/__run-1796513413003.json

[Incubating] Problems report is available at: file:///home/runner/work/plenty-apps/plenty-apps/build/reports/problems/problems-report.html

FAILURE: Build completed with 2 failures.

1: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':commons:compileDebugKotlin' (registered by plugin 'com.android.internal.library').
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.btapi.BuildToolsApiCompilationWork
   > Kotlin compiler: RETURN_TYPE_MISMATCH
       Kotlin compiler error
         Return type mismatch: expected 'Unit', actual 'AlertDialog?'.
--
* What went wrong:
Execution failed for task ':commons:compileReleaseKotlin' (registered by plugin 'com.android.internal.library').
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.btapi.BuildToolsApiCompilationWork
   > Kotlin compiler: RETURN_TYPE_MISMATCH
       Kotlin compiler error
         Return type mismatch: expected 'Unit', actual 'AlertDialog?'.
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
> Task :commons:prepareReleaseArtProfile
> Task :commons:javaPreCompileRelease
> Task :commons:writeReleaseAarMetadata
> Task :commons:mapReleaseSourceSetPaths

> Task :commons:processReleaseManifest
/home/runner/work/plenty-apps/plenty-apps/commons/src/main/AndroidManifest.xml:59:5-61:31 Warning:
	uses-permission#${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION was tagged at AndroidManifest.xml:59 to remove other declarations but no other declaration present
/home/runner/work/plenty-apps/plenty-apps/commons/src/main/AndroidManifest.xml:64:5-66:31 Warning:
	uses-permission#com.samsung.android.providers.context.permission.WRITE_USE_APP_FEATURE_SURVEY was tagged at AndroidManifest.xml:64 to remove other declarations but no other declaration present
/home/runner/work/plenty-apps/plenty-apps/commons/src/main/AndroidManifest.xml:93:9-96:57 Warning:
	activity#com.journeyapps.barcodescanner.CaptureActivity@android:screenOrientation was tagged at AndroidManifest.xml:93 to replace other declarations but no other declaration present

> Task :commons:parseReleaseLocalResources
> Task :commons:mergeReleaseResources
> Task :commons:dataBindingGenBaseClassesRelease
> Task :commons:generateReleaseRFile
> Task :commons:preDebugBuild UP-TO-DATE
> Task :commons:generateDebugResources
> Task :commons:dataBindingMergeDependencyArtifactsDebug
> Task :commons:packageDebugResources
> Task :commons:processDebugNavigationResources
> Task :commons:javaPreCompileDebug
> Task :commons:preDebugUnitTestBuild UP-TO-DATE
> Task :commons:javaPreCompileDebugUnitTest
> Task :commons:parseDebugLocalResources
> Task :commons:dataBindingGenBaseClassesDebug
> Task :commons:generateDebugRFile
> Task :commons:generateDebugUnitTestStubRFile
> Task :commons:verifyReleaseResources
> Task :commons:kspDebugKotlin
> Task :commons:kspReleaseKotlin
> Task :commons:extractReleaseAnnotations

> Task :commons:compileDebugKotlin
w: The argument '-Xcontext-parameters' is redundant for the current language version 2.4.
e: file:///home/runner/work/plenty-apps/plenty-apps/commons/src/main/kotlin/org/plentysoftware/settings/SharedPages.kt:782:121 Return type mismatch: expected 'Unit', actual 'AlertDialog?'.

> Task :commons:compileDebugKotlin FAILED

> Task :commons:compileReleaseKotlin FAILED
w: The argument '-Xcontext-parameters' is redundant for the current language version 2.4.
e: file:///home/runner/work/plenty-apps/plenty-apps/commons/src/main/kotlin/org/plentysoftware/settings/SharedPages.kt:782:121 Return type mismatch: expected 'Unit', actual 'AlertDialog?'.
gradle/actions: Writing build results to /home/runner/work/_temp/.gradle-actions/build-results/__run-1796513413003.json

[Incubating] Problems report is available at: file:///home/runner/work/plenty-apps/plenty-apps/build/reports/problems/problems-report.html

FAILURE: Build completed with 2 failures.

1: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':commons:compileDebugKotlin' (registered by plugin 'com.android.internal.library').
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.btapi.BuildToolsApiCompilationWork
   > Kotlin compiler: RETURN_TYPE_MISMATCH
       Kotlin compiler error
         Return type mismatch: expected 'Unit', actual 'AlertDialog?'.
         Location: /home/runner/work/plenty-apps/plenty-apps/commons/src/main/kotlin/org/plentysoftware/settings/SharedPages.kt:782

* Try:
> Run with --stacktrace option to get the stack trace.
> Run with --info or --debug option to get more log output.
> Run with --scan to get full insights from a Build Scan (powered by Develocity).
> Get more help at https://help.gradle.org.
==============================================================================

2: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':commons:compileReleaseKotlin' (registered by plugin 'com.android.internal.library').
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.btapi.BuildToolsApiCompilationWork
   > Kotlin compiler: RETURN_TYPE_MISMATCH
       Kotlin compiler error
         Return type mismatch: expected 'Unit', actual 'AlertDialog?'.
         Location: /home/runner/work/plenty-apps/plenty-apps/commons/src/main/kotlin/org/plentysoftware/settings/SharedPages.kt:782

* Try:
> Run with --stacktrace option to get the stack trace.
> Run with --info or --debug option to get more log output.
> Run with --scan to get full insights from a Build Scan (powered by Develocity).
> Get more help at https://help.gradle.org.
==============================================================================

Deprecated Gradle features were used in this build, making it incompatible with Gradle 10.

You can use '--warning-mode all' to show the individual deprecation warnings and determine if they come from your own scripts or plugins.

For more on this, please refer to https://docs.gradle.org/9.8.2/userguide/command_line_interface.html#sec:command_line_warnings in the Gradle documentation.

BUILD FAILED in 56s
35 actionable tasks: 35 executed
```
