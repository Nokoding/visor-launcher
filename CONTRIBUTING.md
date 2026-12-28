# Contributing to Visor Launcher

Thanks for looking. Visor is a plain framework Java Android app: no AndroidX, no Gradle, minSdk 28, targetSdk 34. Please keep it that way. A change that adds a dependency, a permission or a new place the app connects to needs a good reason in the pull request, and the README's Privacy section must say it. Contributions are under GPL-3.0.

The repository holds three apps: `deck/` (the TV), `link/` (Visor Link for Android) and `link-ios/` (Visor Link for iPhone and iPad). Each has its own README.

## A note on the name

The project was called Deck before it was called Visor. The old name is still inside the code on purpose, so that nobody's install breaks: the package is `com.nokoding.deck`, the classes are `HomeActivity`, `DeckCmd` and so on, the adb extra is `deck_cmd`, the folders on the TV are under `Android/data/com.nokoding.deck/`, and some script and setting names start with `deck`. Do not rename them. What you see on the TV and in the docs is Visor.

## Build and test on your own computer

You need JDK 17 or newer, `zip`, `python3` and `bash` (on Windows use Git Bash or WSL).

1. Android SDK. Download the command line tools from https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip (use the macOS or Windows build from https://developer.android.com/studio#command-line-tools-only if you are not on Linux), unzip so that `sdkmanager` ends up in `$HOME/sdk/cmdline-tools/latest/bin`, then:
   ```
   yes | $HOME/sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=$HOME/sdk "platforms;android-34" "build-tools;34.0.0" "ndk;27.3.13750724"
   ```
   The NDK builds the AirPlay library. With `VISOR_NET=0` you do not need it.
2. The org.json jar the tests use (Android's org.json is not on a normal JVM):
   ```
   curl -LO https://repo1.maven.org/maven2/org/json/json/20231013/json-20231013.jar
   ```
3. Tests (they need no device):
   ```
   bash deck/tools/test.sh json-20231013.jar
   ```
   A new pure class goes in the file list inside `deck/tools/test.sh`.
4. A debug build with a key of your own:
   ```
   keytool -genkeypair -keystore my.keystore -alias key -keyalg RSA -keysize 2048 -validity 10000
   echo "your-password" > pw.txt
   bash deck/tools/build.sh $HOME/sdk my.keystore pw.txt out/visor.apk
   ```
   The version code and name are set in the `aapt2 link` line of `deck/tools/build.sh` and in `deck/AndroidManifest.xml`. Bump both together.
   A build signed with your own key will not install over a release. Uninstall first.
5. Lint is optional: run Android lint on the Java files with `SKIP_JDK_VERSION_CHECK=1` and `--config deck/lint.xml`. The project expects 0 errors and no new kinds of warning.

## Rules for changes

- Every new Setup row needs a one sentence help text in `RowHelp` (a test checks this).
- Respect Reduce effects: no motion when it is on.
- Pure logic goes in classes with no Android types and gets tests in `deck/tests`.
- Docs are for people who have never seen the project. Plain words, no promises that were not tested. If something was not tried on a real TV, say so.
- Keep the README, `docs/adb-commands.md` and `deck/tools/setup-all.sh` in step: every command appears in all of them.
- Do not add logos, icons or artwork that you did not make or that are not clearly free to redistribute.

## Releases and signing (for maintainers)

The release workflow (`.github/workflows/release.yml`) builds both Android apps in GitHub Actions, signs them with a key kept in repository secrets, takes the iPhone app from a finished "Visor Link for iOS" run, and publishes one release. The key is never in the repository.

1. The secrets are `DECK_KEYSTORE_B64` (the base64 of the keystore) and `DECK_KS_PASS`. The workflow refuses any key whose certificate is not the project's.
2. Write `docs/releases/<tag>.md`.
3. Run the "Visor Link for iOS" workflow on `main` and note the run id.
4. Actions → Release → Run workflow: the tag (such as `v2.67`), the TV version, the Android Link version and the iOS run id. Turn `draft` on to look before publishing.

A fork needs its own key, and its own certificate digest in the workflow. The package name stays `com.nokoding.deck` so that existing installs keep updating.

## Reporting a bug

Open an issue with the bug report form. Say what TV or box, what controller, the Android version, what you pressed, and what you expected. Most features have only been tried on one box, so every report helps.
