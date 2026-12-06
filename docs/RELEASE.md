# Release signing and in-app updates

The updater reads public stable GitHub Releases from this repository, not authenticated Actions artifacts. It downloads only official release assets and validates size, SHA-256, Android package, strictly increasing version code, and signing certificate. Android performs final signature verification and requires the user's permission/confirmation.

## One-time owner setup (do not commit a keystore or password)

Create a long-lived signing key on a trusted local machine with JDK 17 and GitHub CLI:
```bash
umask 077
keytool -genkeypair -v -keystore interior-release.p12 -storetype PKCS12 \
  -alias interior -keyalg RSA -keysize 3072 -validity 10000
gh auth login
REPO=mohamed225369-cmd/AR-Interior-Studio
base64 < interior-release.p12 | tr -d '\n' | gh secret set ANDROID_RELEASE_KEYSTORE_BASE64 --repo "$REPO"
gh secret set ANDROID_RELEASE_STORE_PASSWORD --repo "$REPO"
gh secret set ANDROID_RELEASE_KEY_PASSWORD --repo "$REPO"
gh secret set ANDROID_RELEASE_KEY_ALIAS --repo "$REPO" --body interior
```
For PKCS12 the key password normally equals the store password; enter it in both secret prompts. Back up the keystore and password securely offline. Never paste secrets into a chat or public repo. The workflow cannot provision secrets on the owner's behalf. Alternatively create these four repository Actions secrets at https://github.com/mohamed225369-cmd/AR-Interior-Studio/settings/secrets/actions.

## Publish
After setup, run Android CI on main via Actions > Android CI > Run workflow. The publish job runs only after CI passes on main; if signing secrets are absent it explicitly skips publishing. It signs the release APK using the stored key, checks the certificate, generates update.json and creates a public versioned release (v0.3.0, etc.). No debug builds are auto-published. For subsequent releases increase versionCode and versionName (vMAJOR.MINOR.PATCH) in app/build.gradle.kts; push main. Existing release tags are never overwritten. Keep signing credentials fixed and protect main from untrusted changes; the release job receives the key only on main after CI. Repository owner should review workflows and dependencies before running with release credentials.

## Migration
First install AR-Interior-Studio.apk from the Releases page. Existing debug APKs (including older Actions downloads) may have a different signing certificate; Android will not update them in place. If it refuses, uninstall the debug app once (clears app data; gallery images are separate), install the signed release, and thereafter install updates in-app. On Samsung, allow "Install unknown apps" for AR Interior Studio if prompted; device security policies or Auto Blocker can restrict sideloading. Never bypass organizational device policies. No Play Store distribution is configured.

## Verification
Test the full path with two successive signed releases on a physical device. An Android CI success alone does not prove installation or migration works.
