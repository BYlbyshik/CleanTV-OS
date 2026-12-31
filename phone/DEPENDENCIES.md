# CatTV Installer 0.1.0 · лицензии и исходники

Собственный код установщика распространяется по [GNU GPL версии 3](../LICENSE). Сторонние модули сохраняют свои условия. В меню «Помощь» откройте «Лицензии и код». Этот же [текст](app/src/main/assets/third-party.txt) упакован в APK по пути `assets/third-party.txt`. Для чтения интернет не нужен.

На [странице выпуска](https://github.com/BYlbyshik/CleanTV-OS/releases) вместе с APK публикуются два набора исходников. Скачайте архив проекта для того же тега и файл `CatTV-Installer-0.1.0-dependency-sources.zip`. Первый содержит приложение, ресурсы и файлы сборки. Во втором хранятся исходники зависимостей, включая нативный подмодуль SPAKE2, и контрольные суммы. Для изменения кода и повторной компоновки не требуется ключ подписи разработчика. Ниже приведены команды, позволяющие заменить библиотеку собственной сборкой. При удалении прежнего установщика его локальный ключ ADB удаляется. Разрешите новый ключ на ТВ.

## Release inputs

The table covers the app runtime classpath and native libraries. Tooling, Android platform classes and test-only JUnit are separate. Check the dependency graph in `phone/` with `bash gradlew :app:dependencies --configuration releaseRuntimeClasspath`. The two JitPack groups are restricted to the named modules by `settings.gradle`.

| Component and source | Terms used in this build | Details |
| --- | --- | --- |
| [Android apksig 8.11.1](https://dl.google.com/dl/android/maven2/com/android/tools/build/apksig/8.11.1/apksig-8.11.1-sources.jar) | Apache-2.0 | Android Open Source Project APK signature verification. |
| [LibADB Android 3.1.1](https://github.com/MuntashirAkon/libadb-android/tree/3.1.1) | Apache-2.0 plus file-specific BSD-3-Clause and MIT notices | Upstream [COPYING](https://github.com/MuntashirAkon/libadb-android/blob/3.1.1/COPYING) permits Apache-2.0 or GPL-3.0-or-later. See the SPDX lines for individual files. |
| [SPAKE2 Android 2.2.1](https://github.com/MuntashirAkon/spake2-java/tree/7615ddd680b990e14513ebb66eac4cb0dbf82464) | LGPL-3.0 | Android module of spake2-java. Includes JNI source and CMake configuration. |
| [SPAKE2-C 0d15933](https://github.com/MuntashirAkon/spake2-c/tree/0d15933e5ba3e662cb01245a7ac0dc9fca3eac31) | LGPL-3.0-or-later | Gitlink at `android/src/main/cpp/spake2-c`. Includes LGPL-2.1-or-later SHA-512 code under LGPLv3 here, ISC, MIT, Apache-2.0 headers and public-domain code. |
| [Conscrypt Android 2.10.0](https://github.com/google/conscrypt/tree/2.10.0) | Apache-2.0 | Includes [NOTICE](https://github.com/google/conscrypt/blob/2.10.0/NOTICE) for portions of Netty and Apache Harmony. Chromium notices are in [LICENSE](https://github.com/google/conscrypt/blob/2.10.0/LICENSE). |
| [BoringSSL 3dc4b63](https://github.com/google/boringssl/tree/3dc4b63808921e914a3fb1fa61869abc3938781b) | [Apache-2.0](https://github.com/google/boringssl/blob/3dc4b63808921e914a3fb1fa61869abc3938781b/LICENSE) | Native dependency embedded in Conscrypt. The commit comes from `org/conscrypt/conscrypt.properties` in the AAR's `classes.jar`. |
| [Bouncy Castle bcprov-jdk15to18 1.81](https://github.com/bcgit/bc-java/tree/r1rv81) | [Bouncy Castle license](https://github.com/bcgit/bc-java/blob/r1rv81/LICENSE.md) | Used by LibADB. |
| [AndroidX annotation 1.9.1](https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-jvm/1.9.1/annotation-jvm-1.9.1-sources.jar) | Apache-2.0 | The Android build resolves annotation-jvm. |
| [Kotlin standard library 2.2.0](https://github.com/JetBrains/kotlin/tree/v2.2.0/libraries/stdlib) and [JetBrains annotations 13.0](https://repo.maven.apache.org/maven2/org/jetbrains/annotations/13.0/annotations-13.0-sources.jar) | Apache-2.0 | Kotlin runtime and annotations. |

## Replace or modify SPAKE2

You may modify the library and reverse engineer the combined work to debug those modifications. The distribution provides the complete installer source, library source and build instructions under [LGPLv3 §4(d)(0)](https://opensource.org/license/lgpl-3-0) and [GPLv3 §6(d)](https://opensource.org/license/gpl-3-0). Keep both source downloads and directions with each binary release. Preserve the matching source for as long as that release remains available.

1. Extract the dependency ZIP into a separate work directory. Check `sha256sum -c SHA256SUMS`. Place the native source in the exact submodule directory before building. Use JDK 21, the Android SDK platform and build tools 35, an Android NDK and CMake. Set `ANDROID_HOME` to your SDK. Gradle may fetch plugins and dependencies on first use.

   ```sh
   tar -xzf spake2-java-2.2.1.tar.gz
   native=spake2-java-2.2.1/android/src/main/cpp/spake2-c
   mkdir -p "$native"
   tar -xzf spake2-c-0d15933e5ba3e662cb01245a7ac0dc9fca3eac31.tar.gz \
       --strip-components=1 -C "$native"
   cd spake2-java-2.2.1
   bash gradlew :android:assembleRelease
   ```

2. Make your changes and repeat the last command. Copy the release AAR from `android/build/outputs/aar/` to `phone/app/libs/spake2-custom.aar` in your CleanTV source checkout. Keep the public API and ABI targets compatible or adapt the callers accordingly. In `phone/app/build.gradle`, replace the existing single LibADB dependency line with these entries inside the dependencies block. Keep the Conscrypt dependency.

   ```groovy
   implementation('com.github.MuntashirAkon:libadb-android:3.1.1') {
       exclude group: 'com.github.MuntashirAkon.spake2-java', module: 'spake2-android'
   }
   implementation files('libs/spake2-custom.aar')
   ```

3. In `phone/`, run `bash gradlew :app:assembleDebug` or `gradlew.bat :app:assembleDebug` on Windows. The debug build uses your own local debug key. If switching signing keys, remove only the old phone installer and reauthorize the new ADB identity on your TV. Install the rebuilt APK from `app/build/outputs/apk/debug/` on your phone. No signing key from CleanTV is required. The commands document a rebuild from source, without a claim of byte-identical output or device validation.

## Dependency source archive

The ZIP includes `SOURCE-URLS.tsv` with direct upstream source URLs and `SHA256SUMS` for the exact downloaded snapshots. These are the source inputs for the 0.3.1 release. A response regenerated by a source host may use different archive metadata. In that case use the release copy and verify the tag or commit before substituting a download. For a replacement provider build, follow [Conscrypt's build instructions](https://github.com/google/conscrypt/blob/2.10.0/BUILDING.md) and check out the exact BoringSSL Git commit listed above so the Gradle metadata can record the revision.

```text
3afbe40b278ddea4480ebb8e7b707404f827d8e41b383e12f4b1b0b82dab1d84  libadb-android-3.1.1.tar.gz
ee08d37d187eca2868a66aa49493fc5754e674e506cfeef03300d9b219860e59  spake2-java-2.2.1.tar.gz
6be363cf9d746dc070dec14ed240adaeac8ef60285fcb633121d0a2cbd62700c  spake2-c-0d15933e5ba3e662cb01245a7ac0dc9fca3eac31.tar.gz
25186d46ccca1c3782b5585c39f222ba1766b738e1f2731b213bdeaaad343ac0  bcprov-jdk15to18-1.81-sources.jar
c6ae897fbfb73ca09d4ae31a24bfff85c652097ad10644cdbb738488728cb39b  annotation-jvm-1.9.1-sources.jar
967ad9599254e3a60d96d6c789547cc35c22d770d9c8fb1e3f15fac3b4c3b65d  kotlin-stdlib-2.2.0-sources.jar
42a5e144b8e81d50d6913d1007b695e62e614705268d8cf9f13dbdc478c2c68e  annotations-13.0-sources.jar
b68b093e6f55e331b5d7c462ec16517310608035cf8dca22d16511b4af67a619  conscrypt-2.10.0.tar.gz
ffbe1ec87c755dba418d64e8454f59f312655a6cd853c25e6a14aff512daa60f  boringssl-3dc4b63808921e914a3fb1fa61869abc3938781b.tar.gz
```

The published Conscrypt AAR used for the provider metadata check has SHA-256 `ac0f6c1b6ae6625603b8f68bb1dd5b9120115d97f2428e98679bf97c3e520551`. Inspect its `classes.jar` before updating and review the embedded BoringSSL license at that specific revision.
