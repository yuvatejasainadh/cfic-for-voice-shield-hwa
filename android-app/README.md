<div align="center">
<img width="1200" height="475" alt="GHBanner" src="https://ai.google.dev/static/site-assets/images/share-ais-513315318.png" />
</div>

# VoiceShield – AI-Powered Voice Protection & Authentication

VoiceShield provides institutional-grade voice cloning detection, active call protection, and secure Firebase Phone OTP user authentication integrated with CloudForge backend.

---

## 📱 Firebase Phone Authentication Setup

### 1. Firebase Console Configuration
1. Open the [Firebase Console](https://console.firebase.google.com/).
2. Select your project (`voice-shield-52a23`).
3. Navigate to **Build > Authentication > Sign-in method**.
4. Enable **Phone** authentication under Sign-in providers.

### 2. SHA-1 & SHA-256 Fingerprint Registration
To enable SMS delivery and SafetyNet/Play Integrity verification for Phone Auth, add your application's SHA-1 and SHA-256 fingerprints:

#### Generate SHA-1 / SHA-256 using Gradle:
```bash
./gradlew signingReport
```
Or in Windows PowerShell:
```powershell
.\gradlew.bat signingReport
```

#### Register Fingerprints in Firebase:
1. Go to **Project Settings > General > Your Apps > Android app (`com.aistudio.voiceshield.axkp`)**.
2. Click **Add fingerprint**.
3. Paste the `SHA-1` and `SHA-256` keys obtained from `signingReport`.
4. Download the updated `google-services.json` and place it in the `app/` folder.

### 3. Test Phone Numbers (Development & QA)
To test phone authentication without incurring SMS fees or hitting rate limits:
1. Go to **Firebase Console > Authentication > Settings > Phone numbers for testing**.
2. Add a test phone number and verification code:
   - **Phone Number:** `+91 99999 99999` (or `+91 98765 43210`)
   - **Verification Code:** `123456`
3. Enter these credentials directly in the app for instant authentication.

---

## 🔒 CloudForge Backend Integration Contract

After Firebase authenticates the user's phone number, the Android client retrieves the Firebase ID Token:

```http
POST /api/v2/auth/login
Authorization: Bearer <FIREBASE_ID_TOKEN>
Content-Type: application/json

{
  "id_token": "<FIREBASE_ID_TOKEN>"
}
```

### Backend Validation Flow (Firebase Admin SDK):
```javascript
// Example Node.js / FastAPI Firebase Admin Verification
const decodedToken = await admin.auth().verifyIdToken(idToken);
const uid = decodedToken.uid;
const phoneNumber = decodedToken.phone_number;
```

---

## 🚀 How to Run Locally

1. Open **Android Studio**.
2. Open the project root directory.
3. Ensure `google-services.json` is located in `app/google-services.json`.
4. Run `./gradlew assembleDebug` or click **Run** in Android Studio.
