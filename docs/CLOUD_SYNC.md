# Optional End-to-End Encrypted Cloud Sync (Google Drive `appDataFolder`)

Wallet is **offline-first by default** and never requires an account or subscription.  
If you want to keep your financial data synced across multiple Android devices (such as a phone and a tablet), Wallet includes optional **Zero-Knowledge Encrypted Google Drive Sync** (`v2.1.0+`).

---

## How It Works

1. **Zero-Knowledge Encryption (`AES-256-GCM`)**  
   Before anything leaves your device, Wallet derives a 256-bit key from your chosen **Sync Passphrase** using `PBKDF2WithHmacSHA256` (120,000 iterations) and encrypts your entire ledger with `AES-256-GCM`.
   - Your Sync Passphrase is sealed locally using the **Android Keystore** (`AES/GCM/NoPadding`) — never stored in plain text.
   - Google Drive only ever sees an opaque ciphertext blob (`wallet_sync_v3.walletenc`).

2. **Private `appDataFolder` Scope Only**  
   Wallet only requests `https://www.googleapis.com/auth/drive.appdata`. It **cannot** view, list, read, or modify any of your normal Google Drive files, documents, or photos.

3. **Conflict-Safe Two-Way Merge**  
   Every account, category, transaction (including its split allocations), budget, goal, recurring rule, categorisation rule, and debt entry carries a stable `syncUuid` and `updatedAtEpochMs` timestamp, plus a `sync_tombstones` table for deletions.
   - Concurrent edits on two devices resolve cleanly via Last-Write-Wins (`updatedAtEpochMs`).
   - Deletions propagate reliably across devices without resurrecting deleted rows.
   - Built-in default accounts (`Main Bank`, `Cash Wallet`) and categories share canonical system UUIDs so syncing a phone and tablet never creates duplicate categories.
   - **Attachment coverage:** Receipt photos stay privately on the device where they were scanned/attached; sync preserves the transaction's attachment path metadata, not raw image files.

4. **100% Free Forever ($0 Infrastructure)**  
   Because the encrypted file (< 1 MB) lives inside your own Google Drive app storage quota, Wallet needs zero backend servers, zero paid APIs, and zero subscriptions.

---

## One-Time Google Cloud OAuth Setup (Free, ~3 Minutes)

Google Play Services requires an Android OAuth 2.0 Client ID registered once in Google Cloud Console matching Wallet's package name and signing certificate SHA-1 before live Google Drive authorization succeeds on devices. **No client secret is ever placed inside the APK.**

Follow these steps once:

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create a free project (e.g., `Wallet Personal Sync`).
2. Go to **APIs & Services → Library**, search for **Google Drive API**, and click **Enable**.
3. Go to **Google Auth Platform → Branding / Audience** (or **OAuth consent screen**):
   - Choose **External** (free, no Google Workspace needed).
   - Fill in App Name (`Wallet`) and your email address.
   - Under **Data Access / Scopes**, add `https://www.googleapis.com/auth/drive.appdata`.
   - Under **Audience → Test users**, add your Gmail address (and any family/friends' Gmail addresses who will use Drive Sync on your signed APK — Testing mode supports up to 100 users immediately with zero verification delay).
4. Go to **APIs & Services → Credentials → + Create Credentials → OAuth client ID**:
   - **Application type:** `Android`
   - **Package name:** `app.imtiaz.wallet.v2`
   - **SHA-1 certificate fingerprint:**
     ```text
     FF:9F:BC:61:C0:7B:92:BB:0E:25:49:AB:46:F0:3A:DE:E8:09:4C:8E
     ```
   - Click **Create**.

*(If you build your own fork with a different keystore, run `keytool -list -v -keystore <your.jks>` and register your own SHA-1 instead.)*

---

## Using Cloud Sync on Your Phone & Tablet

1. Open **Wallet → More → Cloud Sync** (or **Settings → Cloud Sync**).
2. **Step 1:** Set your **Sync Passphrase** (at least 6 characters). Remember it — you must enter the exact same passphrase on your second device.
3. **Step 2:** Tap **Connect & Sync with Google Drive** and approve the `drive.appdata` permission prompt.
4. Choose your preferred schedule:
   - **Manual:** Syncs only when you tap **Sync Now**.
   - **Wi-Fi:** Syncs automatically 15 seconds after edits and hourly on Wi-Fi.
   - **Any net:** Syncs automatically over Wi-Fi or mobile data.
5. On your tablet (or second phone), open **Cloud Sync**, enter the **same Sync Passphrase**, and tap **Connect & Sync with Google Drive**. All accounts, categories, transactions, budgets, goals, and rules merge automatically.

---

## Disconnecting or Deleting Cloud Data

- **Pause Sync:** Stops background uploads/downloads immediately; local data remains untouched.
- **Delete Cloud Copy:** Deletes `wallet_sync_v3.walletenc` from your Google Drive `appDataFolder` and turns off sync; local data on your device remains completely untouched.
