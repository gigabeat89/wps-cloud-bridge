# Google OAuth Fallback Plan (No-GMS / HarmonyOS)

## Current Implementation

WPS Cloud Bridge uses **AppAuth (`net.openid.appauth`)** with a Custom URI Scheme redirect:

- **Redirect URI**: `th.gigabeat.wpscloudbridge:/oauth2redirect/google`
- **OAuth Client Type**: Android (requires enabling **Custom URI scheme** under **Advanced Settings** in Google Cloud Console)
- **Why not Google Sign-In / AuthorizationClient SDK?**
  Target devices include **Huawei MatePad (HarmonyOS)**, which do **not** have Google Play Services (GMS). Browser-based OAuth (AppAuth) is required so sign-in works without GMS.

Google currently disables Custom URI schemes by default for new Android OAuth clients (due to app impersonation risks on Android), but still allows opting in via **Advanced Settings → Enable custom URI scheme**.

---

## Fallback Options (If Google Permanently Removes Custom URI Scheme)

If Google removes the **Enable custom URI scheme** toggle for Android clients in the future, migrate to one of the two GMS-free options below:

### Option A: Verified Android App Links (`https://...`) — Recommended for Seamless UX

Google's officially recommended browser-based redirect for Android native apps.

- **Redirect URI**: `https://<your-domain>/oauth2redirect/google`
- **Requirements**:
  1. Host `https://<your-domain>/.well-known/assetlinks.json` (e.g. via GitHub Pages or Cloudflare Pages) containing:
     - `package_name`: `th.gigabeat.wpscloudbridge`
     - `sha256_cert_fingerprints`: release keystore SHA-256
  2. Add an `android:autoVerify="true"` HTTPS `<intent-filter>` to AppAuth's `RedirectUriReceiverActivity` in `app/src/main/AndroidManifest.xml`.
  3. Update `OAuthConfigRepository.GOOGLE_REDIRECT_URI` to the `https://` URL.
- **Pros**:
  - Still uses an **Android** OAuth client (no `client_secret` needed).
  - Automatic redirect back into the app with no manual tab switching.
- **Cons / Things to Verify**:
  - Requires maintaining an HTTPS domain hosting `assetlinks.json`.
  - Must verify that HarmonyOS (MatePad) honors `android:autoVerify="true"` App Links reliably without GMS.

### Option B: Loopback IP Redirect (`http://127.0.0.1:<port>`) — Zero-Domain Fallback

Google officially supports loopback IP redirects for native/installed apps (`https://developers.google.com/identity/protocols/oauth2/native-app#redirect-uri_loopback`).

- **Redirect URI**: `http://127.0.0.1:<ephemeral-port>/oauth2redirect/google`
- **Requirements**:
  1. Start a short-lived local `ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))` right before launching the browser.
  2. Build the Google OAuth URL with PKCE (`code_challenge_method=S256`) and `redirect_uri=http://127.0.0.1:<port>/oauth2redirect/google`.
  3. Capture the `code` and `state` query parameters on the loopback socket, respond with a minimal HTML page confirming sign-in (and attempting to focus/return to the app), then close the socket.
  4. Exchange the authorization code at `https://oauth2.googleapis.com/token`.
- **Pros**:
  - Works 100% without GMS, without App Links verification, and without owning any domain.
- **Cons**:
  - Requires users to create a **Desktop app** OAuth client in Google Cloud Console (which also generates a `client_secret` that must be entered alongside `client_id` in Settings, or handled via the installed-app flow).
  - Slightly less seamless return to the app than App Links.

---

## Related Notes

- **7-Day Refresh Token Expiration**: External Google OAuth apps in `Testing` publishing status expire refresh tokens after 7 days (`refresh_token_expires_in` = ~604,799s). Publishing the app (`In production`) removes the 7-day limit (up to 100 users without Google verification).
- **App Safeguards Already Implemented**:
  - `OAuthManager` reads `refresh_token_expires_in`, shows a countdown badge on Google Drive accounts, and supports proactive **Re-authenticate** from the account overflow (`...`) menu.
  - HTTP 401 responses trigger `OAuthManager.handleUnauthorized()` to detect revoked tokens immediately and prompt re-sign-in.
  - `OAuthScopeValidator` verifies `https://www.googleapis.com/auth/drive` was granted on Google's granular consent screen.

## Key Files Involved in a Future Migration

- `app/src/main/java/th/gigabeat/wpscloudbridge/data/auth/OAuthConfigRepository.kt`
- `app/src/main/java/th/gigabeat/wpscloudbridge/data/auth/OAuthManager.kt`
- `app/src/main/AndroidManifest.xml`
- `app/build.gradle.kts` (`manifestPlaceholders["appAuthRedirectScheme"]`)
