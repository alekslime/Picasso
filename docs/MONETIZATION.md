# Monetization setup

The app compiles and runs without any of this — each backend degrades
gracefully (test ads, sign-in disabled notice, billing unavailable notice).
Fill these in before a store release:

The ad and sign-in IDs are not in the repo. `app/build.gradle.kts` reads them
from environment variables (or Gradle properties in `~/.gradle/gradle.properties`);
for tagged releases, add them as repository secrets with the same names.

| Variable | What it is |
| --- | --- |
| `PICASSO_ADMOB_APP_ID` | AdMob app ID (`ca-app-pub-…~…`) |
| `PICASSO_ADMOB_BANNER_ID` | AdMob banner unit ID (`ca-app-pub-…/…`) |
| `PICASSO_GOOGLE_WEB_CLIENT_ID` | OAuth **Web** client ID for Google sign-in |

Debug builds always show Google's test ads, whatever is set. A signed release
of the base edition (`PICASSO_KEYSTORE_FILE` set) fails if either AdMob ID is
missing, so a Play build can't ship test ads. Without the web client ID,
sign-in shows its "not configured" notice.

1. **Google sign-in**: Cloud Console → APIs & Services → Credentials →
   create an **OAuth 2.0 Client ID of type Web application** (not Android).
   Set it as `PICASSO_GOOGLE_WEB_CLIENT_ID`.
2. **AdMob**: create the app in the AdMob console, then a banner unit, and
   set `PICASSO_ADMOB_APP_ID` and `PICASSO_ADMOB_BANNER_ID`. Under AdMob →
   Privacy & messaging, configure the EEA consent message (the app shows it
   via UMP).
3. **Billing**: Play Console → Monetize → In-app products → create a
   one-time product with ID `picasso_pro` (or change `pro_product_id` in
   `monetization.xml` to match). Add license-test accounts under Setup →
   License testing and test with those accounts first.
4. **Account deletion** (Play requirement, already in-app): Settings →
   Delete account erases the stored profile; the policy above states what
   stays (on-device tracings) and why.
