# คู่มือการสร้าง Google Client ID สำหรับ WPS Cloud Bridge

[🇬🇧 English Version](./README.en.md)

คู่มือนี้สรุปขั้นตอนการสร้าง **Google OAuth Client ID (Android)** เพื่อใช้เชื่อมต่อ Google Drive กับแอพ **WPS Cloud Bridge** โดยไม่เสียค่าใช้จ่าย

---

## ขั้นตอนที่ 1–2: สร้าง Project และเปิดใช้งาน Google Drive API

![ขั้นตอนที่ 1-2 สร้าง Project และเปิด Google Drive API](./images/step1-enable-drive-api.jpg)

1. เข้าเว็บ [Google Cloud Console](https://console.cloud.google.com/) และล็อกอินด้วยบัญชี Google
2. กดเมนูเลือกโปรเจกต์ด้านบนซ้าย → กด **New Project** *(หมายเลข 1)* → ตั้งชื่อ (เช่น `WPS Cloud Bridge`) → กด **Create** แล้วเลือกโปรเจกต์ที่เพิ่งสร้าง
3. ไปที่เมนู **APIs & Services → Library** → ค้นหาคำว่า `Google Drive API`
4. กดเข้าไปที่ **Google Drive API** แล้วกดปุ่มสีน้ำเงิน **ENABLE** *(หมายเลข 2)*

---

## ขั้นตอนที่ 3–4: ตั้งค่า Google Auth Platform และกด Publish App

![ขั้นตอนที่ 3-4 ตั้งค่า Audience และกด Publish App](./images/step2-auth-publish.jpg)

1. ไปที่เมนู **Google Auth Platform** (หรือค้นหา `Google Auth Platform` ในช่องค้นหาด้านบน)
   - หากยังไม่เคยตั้งค่า กด **Get Started** → กรอกชื่อแอพ (เช่น `WPS Cloud Bridge`) และอีเมลติดต่อ → เลือก Audience เป็น **External** → กดสร้างให้เรียบร้อย
2. ที่เมนูด้านซ้าย เลือก **Branding** แล้วกรอกข้อมูลดังนี้:
   - **Application home page**: `https://github.com`
   - **Application privacy policy link**: `https://github.com`
   - **Authorized domains**: กด **+ Add domain** → ใส่ `github.com`
   - กดปุ่ม **Save** ด้านล่างสุด
3. ที่เมนูด้านซ้าย เลือก **Audience** ตรวจสอบว่า **User type** เป็น **External** *(หมายเลข 3)*
4. ที่หัวข้อ **Publishing status** กดปุ่มสีน้ำเงิน **PUBLISH APP** → กด **CONFIRM** *(หมายเลข 4)*

---

## ขั้นตอนที่ 5: สร้าง OAuth Client ID (Android)

![ขั้นตอนที่ 5 สร้าง OAuth Client ID สำหรับ Android](./images/step3-create-client-id.jpg)

1. ที่เมนูด้านซ้ายของ **Google Auth Platform** เลือก **Clients** → กด **+ Create Client** (หรือ **APIs & Services → Credentials → + CREATE CREDENTIALS → OAuth client ID**)
2. กรอกรายละเอียดให้ตรงตามนี้:
   - **Application type** *(5A)*: เลือก **Android**
   - **Name**: ตั้งชื่ออะไรก็ได้ เช่น `WPS Cloud Bridge`
   - **Package name** *(5B)*: `th.gigabeat.wpscloudbridge`
   - **SHA-1 certificate fingerprint** *(5C)*: เปิดแอพ **WPS Cloud Bridge → Settings → Advanced · Google Drive OAuth Client ID** เลื่อนลงไปที่หัวข้อ **App Registration Details** แล้วกดปุ่ม Copy ที่ช่อง **Signing SHA-1** *(ดูตำแหน่ง 5C ในรูปขั้นตอนที่ 6)* นำมาวางในช่องนี้
   - **Enable custom URI scheme** *(5D)*: **ติ๊กถูกเปิดไว้**
3. กดปุ่ม **CREATE**
4. จะมีหน้าต่าง **OAuth client created** เด้งขึ้นมา ให้กดปุ่ม **Copy** *(5E)* เพื่อคัดลอกค่า **Your Client ID** (ลงท้ายด้วย `.apps.googleusercontent.com`)

---

## ขั้นตอนที่ 6: นำ Client ID มาวางในแอพ WPS Cloud Bridge

![ขั้นตอนที่ 6 นำ Client ID มาวางในหน้า Settings ของแอพ](./images/step4-app-settings.jpg)

1. เปิดแอพ **WPS Cloud Bridge** → ไปที่ **Settings → Advanced · Google Drive OAuth Client ID**
2. วางค่า Client ID ที่คัดลอกมาลงในช่อง **Google Client ID** *(6A)*
3. กดปุ่ม **Save** *(6B)*
4. กลับไปที่หน้า **Add Account → Google Drive** เพื่อล็อกอินได้เลย

---

## ขั้นตอนที่ 7: ยืนยันและอนุญาตสิทธิ์เข้าถึง Google Drive ตอนล็อกอิน

![ขั้นตอนที่ 7A กด Advanced แล้วกด Go to WPS Cloud Bridge (unsafe)](./images/step7a-unverified-app.jpg)

1. หาก Google แสดงหน้าเตือน **"Google hasn't verified this app"** (ปกติสำหรับ Client ID ที่สร้างใช้เอง) ให้กด **Advanced (ขั้นสูง)** แล้วกดลิงก์ **Go to WPS Cloud Bridge (unsafe)** *(7A)*

![ขั้นตอนที่ 7B กดปุ่ม Continue เพื่อยืนยัน](./images/step7b-confirm-continue.jpg)

2. หากขึ้นหน้ายืนยันการเข้าถึงบัญชี Google ให้กดปุ่ม **Continue (ดำเนินการต่อ)** *(7B)*

![ขั้นตอนที่ 7 ติ๊กช่องอนุญาตสิทธิ์ Google Drive แล้วกดดำเนินการต่อ](./images/step5-google-consent.jpg)

3. ในหน้า **Select what WPS Cloud Bridge can access** ให้ **ติ๊กถูก** ที่ช่อง **See, edit, create, and delete all of your Google Drive files** แล้วกดปุ่ม **Continue (ดำเนินการต่อ)** เพื่อกลับเข้าสู่แอพและเริ่มใช้งานได้ทันที

---

## ปัญหาที่พบบ่อย (Troubleshooting)

| อาการ / Error | สาเหตุ | วิธีแก้ |
|---|---|---|
| `Error 403: access_denied` หรือเซสชันหมดอายุทุก 7 วัน | ยังไม่ได้กด **PUBLISH APP** (สถานะยังเป็น Testing) | กลับไปที่ **Google Auth Platform → Audience** แล้วกดปุ่ม **PUBLISH APP → CONFIRM** จากนั้นล็อกอินใหม่อีกครั้ง |
| `Error 400: invalid_request` / ล็อกอินแล้วไม่เด้งกลับแอพ | ลืมติ๊ก **Enable custom URI scheme** หรือกรอก Package name / SHA-1 ผิด | เปิดแก้ไข Android Client เดิม ตรวจสอบ `th.gigabeat.wpscloudbridge`, SHA-1 และติ๊ก **Enable custom URI scheme** ให้เรียบร้อย |
| ล็อกอินแล้วขึ้นแจ้งว่ายังไม่ได้อนุญาตสิทธิ์ Google Drive | ลืมติ๊กช่องอนุญาตเข้าถึง Google Drive ในหน้าล็อกอินของ Google | กดเข้าสู่ระบบอีกครั้ง แล้วติ๊กถูกที่ช่อง **ดู แก้ไข สร้าง และลบไฟล์ Google ไดรฟ์ทั้งหมด** ก่อนกด **ดำเนินการต่อ** |
| ล็อกอินผ่านแต่เปิดโฟลเดอร์ Google Drive ไม่ได้ (403) | ยังไม่ได้เปิด **Google Drive API** | กลับไปที่ **APIs & Services → Library** ค้นหา `Google Drive API` แล้วกด **ENABLE** |
