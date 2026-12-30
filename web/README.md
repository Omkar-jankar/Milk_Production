# DairySphere Management — Free Web Version

Responsive React + TypeScript + Vite + Tailwind CSS v4 web application for **DairySphere Management**, sharing the existing Firebase project (`gen-lang-client-0197597636`) and named Firestore database (`ai-studio-android-omkardai-465a6b70-39e7-478b-af2f-d73d19fe8744`) on the **Firebase Spark Free Plan**.

> **Zero changes** were made to the Android app, Room schema (v18), `applicationId`, signing configuration, `firebase.json`, `firestore.rules`, or `storage.rules`.

## Local Setup

1. Register a **Web App** inside Firebase Console → Project Settings (`gen-lang-client-0197597636`).
2. Copy `web/.env.example` to `web/.env` and fill in your `VITE_FIREBASE_*` keys. (Do not commit `web/.env`.)
3. Run locally:
   ```bash
   npm --prefix web install
   npm --prefix web run dev
   ```
4. Build production bundle:
   ```bash
   npm --prefix web run typecheck
   npm --prefix web run build
   ```

## Free Firebase Hosting Deployment (After Approval)

Deploy using the standalone config `web/firebase.hosting.json` so root `firebase.json` remains untouched:

```bash
npm --prefix web run build
firebase deploy --only hosting --config web/firebase.hosting.json --project gen-lang-client-0197597636
```

Wait for explicit approval before deploying. Firebase Hosting serves free HTTPS at `https://gen-lang-client-0197597636.web.app` and auto-provides `/__/firebase/init.json`.

## Compatibility Notes & Honest Limitations

- **Global Admin (`ADM-001`):** Fully compatible (Email/Password + `admin == true && role == "ADMIN"` custom claim + active `/admins/{uid}` document).
- **Dairy Owner:** Fully compatible (`/owner_login_directory/{keyHash}` lookup, `/owners/{uid}`, `/dairies/{tenantDairyId}/meta/access`, devices/sessions, real-time `sync_records` + `sync_operations`).
- **Customer Portal:** Android's current customer login (`CustomerAuthRepositoryImpl.kt`) is offline Room-only with zero Firebase Auth/Firestore calls. The Web Customer Portal supports customers linked to Firebase Auth + `/dairies/{dairyId}/customer_portal/{uid}` + `/dairies/{dairyId}/customer_slips` (read-only).
- **Android-to-Web Data Visibility:** Records saved offline on Android Room appear on the Web Portal once the Android Owner device signs in to Cloud Auth and pushes its sync queue.
- **Unchanged Rules Mapping:** `TEN_DAY_BILL` and `MILK_SALE` are not standalone enum values in existing `firestore.rules`. On Web, 10-day bills calculate live and sync as `SALARY_SLIP` + `RECEIPT`; milk sales sync as `DAIRY_INCOME` with category `MILK_SALES`.
- **Android-Only Features:** Local Room `.db` backups, SQLCipher encryption, Google Drive Android backups, App Check Play Integrity, and native Android PDF/printing services are not available in browsers. Web uses browser Print/PDF (`window.print()`) and UTF-8 BOM formula-safe CSV exports.

## Spark Free Plan Quotas

- **Firebase Hosting:** 10 GB storage, 360 MB/day transfer, free `*.web.app` HTTPS.
- **Cloud Firestore:** 1 GiB storage, 50K reads/day, 20K writes/day, 20K deletes/day.
- **Firebase Auth:** Email/Password sign-in included free (no Cloud Functions / Admin SDK on Spark).
