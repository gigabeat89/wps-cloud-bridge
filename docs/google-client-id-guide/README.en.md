# How to Create a Google Client ID for WPS Cloud Bridge

[🇹🇭 เวอร์ชันภาษาไทย](./README.th.md)

This guide walks you through creating a free **Google OAuth Client ID (Android)** to connect Google Drive with **WPS Cloud Bridge**.

---

## Steps 1–2: Create a Project and Enable Google Drive API

![Steps 1-2 Create a Project and Enable Google Drive API](./images/step1-enable-drive-api.jpg)

1. Open [Google Cloud Console](https://console.cloud.google.com/) and sign in with your Google account.
2. Click the project selector at the top-left → click **New Project** *(1)* → enter a name (e.g. `WPS Cloud Bridge`) → click **Create**, then select the newly created project.
3. Go to **APIs & Services → Library** and search for `Google Drive API`.
4. Open **Google Drive API** and click the blue **ENABLE** button *(2)*.

---

## Steps 3–4: Configure Google Auth Platform and Click Publish App

![Steps 3-4 Configure Audience and Publish App](./images/step2-auth-publish.jpg)

1. Open **Google Auth Platform** from the navigation menu (or search for `Google Auth Platform` in the top search bar).
   - If you haven't set it up yet, click **Get Started** → enter an app name (e.g. `WPS Cloud Bridge`) and contact email → choose **External** → finish setup.
2. In the left sidebar, select **Branding** and fill in the following fields:
   - **Application home page**: `https://github.com`
   - **Application privacy policy link**: `https://github.com`
   - **Authorized domains**: Click **+ Add domain** → enter `github.com`
   - Click **Save** at the bottom.
3. In the left sidebar, select **Audience** and verify that **User type** is **External** *(3)*.
4. Under **Publishing status**, click the blue **PUBLISH APP** button → click **CONFIRM** *(4)*.

---

## Step 5: Create an OAuth Client ID (Android)

![Step 5 Create an Android OAuth Client ID](./images/step3-create-client-id.jpg)

1. In the left sidebar of **Google Auth Platform**, select **Clients** → click **+ Create Client** (or go to **APIs & Services → Credentials → + CREATE CREDENTIALS → OAuth client ID**).
2. Fill in the form with the following values:
   - **Application type** *(5A)*: Select **Android**
   - **Name**: Any name you like, e.g. `WPS Cloud Bridge`
   - **Package name** *(5B)*: `th.gigabeat.wpscloudbridge`
   - **SHA-1 certificate fingerprint** *(5C)*: Open **WPS Cloud Bridge → Settings → Advanced · Google Drive OAuth Client ID**, scroll down to **App Registration Details**, copy **Signing SHA-1** *(see 5C in Step 6 screenshot)*, and paste it here
   - **Enable custom URI scheme** *(5D)*: **Check this box**
3. Click **CREATE**.
4. In the **OAuth client created** popup, click the **Copy** button *(5E)* to copy **Your Client ID** (ends with `.apps.googleusercontent.com`).

---

## Step 6: Paste the Client ID into WPS Cloud Bridge

![Step 6 Paste the Client ID into App Settings](./images/step4-app-settings.jpg)

1. Open **WPS Cloud Bridge** → go to **Settings → Advanced · Google Drive OAuth Client ID**.
2. Paste your copied Client ID into the **Google Client ID** field *(6A)*.
3. Tap **Save** *(6B)*.
4. Return to **Add Account → Google Drive** and sign in.

---

## Step 7: Confirm and Grant Google Drive Permission on Sign-In

![Step 7A Tap Advanced and Go to WPS Cloud Bridge (unsafe)](./images/step7a-unverified-app.jpg)

1. If Google shows the **"Google hasn't verified this app"** warning (normal for a personal Client ID), tap **Advanced**, then tap **Go to WPS Cloud Bridge (unsafe)** *(7A)*.

![Step 7B Tap Continue on the confirmation screen](./images/step7b-confirm-continue.jpg)

2. On the Google Account confirmation screen, tap **Continue** *(7B)*.

![Step 7 Check the Google Drive access box and tap Continue](./images/step5-google-consent.jpg)

3. On the **Select what WPS Cloud Bridge can access** screen, **check the box** for **See, edit, create, and delete all of your Google Drive files**, then tap **Continue** to return to the app and start using Google Drive.

---

## Troubleshooting

| Issue / Error | Cause | Fix |
|---|---|---|
| `Error 403: access_denied` or session expires after 7 days | App is still in **Testing** status instead of **In production** | Go to **Google Auth Platform → Audience**, click **PUBLISH APP → CONFIRM**, then sign in again |
| `Error 400: invalid_request` / Browser does not return to the app | **Enable custom URI scheme** is unchecked, or Package name / SHA-1 does not match | Edit your Android Client ID, verify `th.gigabeat.wpscloudbridge`, SHA-1, and ensure **Enable custom URI scheme** is checked |
| Prompt says Google Drive permission was not granted | The Google Drive access checkbox was left unchecked on the Google consent screen | Sign in again and check the box for **See, edit, create, and delete all of your Google Drive files** before tapping **Continue** |
| Signed in, but Google Drive folders fail to load (403) | **Google Drive API** is not enabled | Go to **APIs & Services → Library**, search for `Google Drive API`, and click **ENABLE** |
