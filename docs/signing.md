# Signing the tablet app

Android installs an update only over an app signed with the same key. The [test APK workflow](../.github/workflows/prokhat-arm64.yml) signs with a permanent key once this repository has these two [Actions secrets](https://github.com/70hassan-hub/ProKhat/settings/secrets/actions):

| Secret | What it holds |
| --- | --- |
| `PROKHAT_KEYSTORE_BASE64` | The keystore file, as Base64 text |
| `PROKHAT_KEYSTORE_PASSWORD` | Its password |

With neither, each build gets a temporary key and can't update an installed app. With only one, the build stops.

## Make the key, once

`keytool` comes with any JDK, and with Android Studio. It asks for a new password, then writes `prokhat.p12`:

```sh
keytool -genkeypair -keystore prokhat.p12 -storetype PKCS12 -alias prokhat -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=ProKhat"
```

Then make the text for the first secret. On macOS or Linux:

```sh
base64 < prokhat.p12 > prokhat-base64.txt
```

In Windows PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\prokhat.p12")) | Set-Content prokhat-base64.txt
```

Paste all of `prokhat-base64.txt` into `PROKHAT_KEYSTORE_BASE64` and the password into `PROKHAT_KEYSTORE_PASSWORD`. Then delete `prokhat-base64.txt`.

**Keep `prokhat.p12` and its password somewhere safe outside GitHub**, which never shows a secret again. If they are lost, no later build can update the installed app. Never commit them: this repository is public, and anyone with the key can sign an app that replaces yours.

To see at once whether GitHub has both, run [Signing secrets check](../.github/workflows/signing-check.yml). It needs a moment, not a whole build, and shows no values.

## The first build with it

The app already on the tablet has another key. Export its artwork, brushes and grids, uninstall it, then install the new build. Later builds install over it. Each run's summary shows the key's fingerprint, which stays the same from build to build.
