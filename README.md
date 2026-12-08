# My Space — Android app

Android client of [my.inworks.uk](https://my.inworks.uk) (`uk.inworks.myspace`): the site in a WebView,
push notifications through Firebase Cloud Messaging, saving received photos and videos to the gallery.

## Build

Gradle 8.14.1 (wrapper), Android Gradle Plugin 8.10.1, JDK 17, compileSdk/targetSdk 35, minSdk 23.

Release APKs are built by GitHub Actions (`.github/workflows/android.yml`): run the workflow by hand or push a
tag `v*`. The signed APK is attached to the run as the artifact `my-space-apk`.

The signing key, its passwords and the Firebase config are not in this repository. The workflow takes them
from the repository secrets:

| Secret | What |
|---|---|
| `MYSPACE_KEYSTORE_B64` | the release keystore, base64 |
| `MYSPACE_STORE_PASSWORD`, `MYSPACE_KEY_ALIAS`, `MYSPACE_KEY_PASSWORD` | its password, alias and key password |
| `MYSPACE_GOOGLE_SERVICES_JSON` | `app/google-services.json` |

The workflow refuses to give out an APK that is not signed with the My Space key:
SHA-256 `FB:F2:79:B6:00:7D:4F:9C:07:68:FA:D7:A6:58:DE:46:3F:B6:F4:1F:CA:F8:8E:55:E8:07:DB:FC:E2:B7:66:02`.

Local build: put `google-services.json` into `app/`, point `MYSPACE_SIGNING` at a properties file with
`storeFile`, `storePassword`, `keyAlias`, `keyPassword`, then `gradlew assembleRelease`.
Without `MYSPACE_SIGNING` only `gradlew assembleDebug` works.

© INWORKS GROUP
