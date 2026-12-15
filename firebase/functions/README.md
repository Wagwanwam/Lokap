# Lokap push notifications

The push logic lives in `src/dispatch.js`. It keeps the existing in-app notification history
and sends a visible Android push through FCM when the recipient has an enabled registration.
It runs in one of two ways:

- **Spark (free, current):** `api/push.js` is an HTTP relay on Vercel Hobby. Right after the app
  commits a notification, `PushTriggerWorker` POSTs `{ items: [{ recipientId, notificationId }] }`
  (at most 50) with the writer's Firebase ID token. The relay only accepts the account that wrote
  each notification (`actorId` = token uid) and reads everything it sends from Firestore. It answers
  204 (sent or skipped), 503 (retry later), 429 (too many calls, retry later) or another 4xx
  (retrying cannot help). See "Relay abuse limits" below.
- **Blaze:** `sendNotificationPush` (`src/index.js`) is a Cloud Functions v2 trigger on
  `users/{uid}/notifications/{notificationId}` in `asia-southeast1`.

Both paths share one `pushDeliveries` receipt per notification (keyed by path and creation time),
so enabling both never pushes a notification twice.

## Free deployment on Vercel (Spark)

1. Firebase Console → Project settings → **Cloud Messaging**: "Firebase Cloud Messaging API (V1)"
   must be enabled. **Service accounts** → *Generate new private key*. Keep the JSON outside git
   (`*-firebase-adminsdk-*.json` is ignored) and never in `app/`.
2. From `Lokap/firebase/functions`, with a free Vercel account:

   ```sh
   npm ci && npm test
   npx vercel login
   npx vercel link   # new project, e.g. lokap-push, code in ./
   npx vercel env add FIREBASE_SERVICE_ACCOUNT production < /path/to/lokap-1933c-firebase-adminsdk-….json
   npx vercel deploy --prod
   ```

3. `curl -s -o /dev/null -w '%{http_code}\n' https://<project>.vercel.app/api/push` must print
   **405** (the relay only accepts POST). 401 means the URL is behind Vercel Deployment Protection
   (use the production domain, not the per-deployment URL); 500 means `FIREBASE_SERVICE_ACCOUNT`
   is missing or not the whole JSON file.
4. Put `PUSH_RELAY_URL=https://<project>.vercel.app/api/push` in `Lokap/.env`, then rebuild and
   install the app. Empty = the app never calls the relay (emulator builds never do).

`vercel.json` pins the function to Singapore (`sin1`, next to Firestore `asia-southeast1`), and
`.vercelignore` keeps keys and tests out of the upload. Hobby includes 1,000,000 invocations and
4 CPU-hours a month; past that Vercel pauses the project instead of billing. Each push costs about
10 Firestore reads and 3 writes. The `pushDeliveries` TTL needs billing, so on Spark receipts
(no tokens or contents) stay until deleted.

### Relay abuse limits

Each item costs at least one Firestore read (even an invented ID), and Spark allows 50,000 reads a
day. Before the first read the relay refuses:

- **403** when the ID token's `email_verified` is not `true` (the app already refreshes the token
  right after the user confirms the email link; Google accounts are verified).
- **429** when one uid sends more than 30 requests or 200 items within a sliding 60 seconds
  (`src/rate-limit.js`). Repeated items in one batch are read once.

The rate limit lives in the memory of one Vercel instance (Hobby has no free KV): Vercel may run
several instances at once and recycles idle ones, so it slows a single abusive account down but is
not a global quota. The main barrier is still Security Rules (only verified accounts that really
wrote a notification can make the relay push it). Note that 200 items a minute sustained is still
up to ~288,000 reads a day, so a determined verified account can only be slowed, not stopped.

`PushTriggerWorker` currently treats every 4xx as final, so a 429 drops that push (the in-app
notification stays).

## Signed uploads, account deletion and the web page (same Vercel project)

| Route | File | Logic | Tests |
| --- | --- | --- | --- |
| `POST /api/sign-upload` | `api/sign-upload.js` | `src/sign-upload.js`, `src/cloudinary.js` | `test/sign-upload.test.js`, `test/cloudinary.test.js` |
| `POST /api/public-authors` | `api/public-authors.js` | `src/public-authors.js` | `test/public-authors.test.js` |
| `POST /api/delete-post-image` | `api/delete-post-image.js` | `src/delete-post-image.js` | `test/delete-post-image.test.js` |
| `POST /api/delete-account` | `api/delete-account.js` (`maxDuration` 60 s) | `src/delete-account.js`, `src/account-deletion.js` | `test/delete-account.test.js`, `test/account-deletion.test.js` |
| `GET /api/web-config` | `api/web-config.js` | `src/web-config.js` | `test/web-config.test.js` |
| `/xoa-tai-khoan` | `public/xoa-tai-khoan.html` + `.js` | static, served from `public/` (`cleanUrls`) | (by hand, see below) |

Every JSON error has the form `{"error":"<code>"}`; answers are `Cache-Control: no-store` except
`web-config` (public, 5 minutes). The rate limits reuse `src/rate-limit.js` (per uid, per instance).

### Environment variables (Vercel → Project → Settings → Environment Variables, Production)

| Variable | Used by | Notes |
| --- | --- | --- |
| `FIREBASE_SERVICE_ACCOUNT` | all | already set for `/api/push`; `web-config` only reads its `project_id` |
| `CLOUDINARY_CLOUD_NAME` | sign-upload, delete-post-image, delete-account | same value as the app's `.env` |
| `CLOUDINARY_API_KEY` | sign-upload, delete-post-image, delete-account | Cloudinary Console → Settings → API Keys |
| `CLOUDINARY_API_SECRET` | sign-upload, delete-post-image, delete-account | **secret**: only here, never in the app, git or a response |
| `CLOUDINARY_UPLOAD_PRESET` | sign-upload | optional; the preset name the app uses, so its settings still apply |
| `FIREBASE_WEB_API_KEY` | web-config | apiKey of a Firebase **Web** app (the Android key is restricted to the app) |
| `FIREBASE_AUTH_DOMAIN` | web-config | optional, default `<projectId>.firebaseapp.com` |

Add each with `npx vercel env add <NAME> production` (paste the value at the prompt, not on the
command line), then redeploy: variables only reach new deployments. Without the three required
`CLOUDINARY_*` values, sign-upload answers 503 `not_configured` and delete-account skips images.

### `POST /api/sign-upload`

Request: `Authorization: Bearer <Firebase ID token>`, JSON
`{"kind":"post"|"avatar"|"history"|"reshoot"|"twinshot","publicId":"..."}`.
`post` needs `publicId` matching `^[A-Za-z0-9_-]{1,64}$` (the post id), `avatar` needs
`^avatar_[0-9]{1,20}$`; `history`, `reshoot` and `twinshot` need `^[0-9a-f]{32}$` (a UUID without
dashes, lowercase). The folder comes from the verified uid: `lokap/posts/<uid>`, `lokap/avatars/<uid>`,
`lokap/history/<uid>`, `lokap/reshoot/<uid>` or `lokap/twinshot/<uid>` (what `CloudinaryUploader`
uses); anything else in the body is ignored.

| Status | Body | When |
| --- | --- | --- |
| 200 | `{"cloudName","apiKey","timestamp","signature","folder","publicId","overwrite":false,"uploadPreset":<string\|null>}` | signed |
| 503 | `{"error":"not_configured"}` | a `CLOUDINARY_*` value is missing (checked first): the app uploads unsigned as before |
| 405 / 401 / 403 | `method_not_allowed` / `unauthenticated` / `email_not_verified` | not POST / no or invalid token / `email_verified` not `true` |
| 400 / 429 | `invalid_request` / `rate_limited` | bad kind or publicId / over 30 signatures a minute |

The signature is SHA-1 (hex) of `folder=…&overwrite=false&public_id=…&timestamp=…[&upload_preset=…]`
(keys sorted, values raw) followed by the API secret, as Cloudinary documents. The app then POSTs
multipart to `https://api.cloudinary.com/v1_1/<cloudName>/image/upload` with `file`, `api_key`,
`timestamp`, `signature`, `folder`, `public_id`, `overwrite=false` and `upload_preset` when not null.
Any other parameter breaks the signature, and Cloudinary rejects signatures older than one hour.
`overwrite=false` keeps retries safe: uploading the same `public_id` again returns the existing image.

### `POST /api/public-authors`

Use a verified Firebase ID token in the Authorization bearer header. Send JSON with
`limit` (1–2000 posts) and `cutoff` (epoch milliseconds). To filter, add both `field`
(`provinceCode`, `wardCode` or `landmarkId`) and its string `value`. No author input is accepted.

The relay reads only `authorId` from active public posts due by the earlier of the cutoff and server time.
The newest eligible posts count toward the limit even if the same author appears twice. It excludes
pairs from `feedExclusions` and both directions of `blocks` before counting. If a page falls short,
the query window doubles until full or exhausted. HTTP 200 returns `{"authors":["uid",...]}` in order
of first appearance. The app still reads posts under Firestore Rules. Each uid can request up to
30 calls and 10,000 posts per minute per instance. An exclusion or query failure returns 503.

### `POST /api/delete-post-image`

Send `{"postId":"..."}` with a verified Firebase ID token in the Authorization bearer header.
The caller must own a Firestore post already marked `deleting`. The relay checks the stored image
identifier against the post ID and owner before removing the asset. A missing Cloudinary configuration
returns 503 `not_configured`. Temporary failures return 503 `cleanup_incomplete` for retry.
Deploy this endpoint alongside the app and the updated Firestore Rules.

### `POST /api/delete-account`

Request: `Authorization: Bearer <Firebase ID token>`, no body. The token's `auth_time` must be at most
10 minutes old (the email does not need to be verified). Uses the Admin SDK, so Security Rules do not
apply. Every step deletes only what is still there: calling again after a timeout or a 503 finishes
the job, and a call after full success changes nothing (`auth/user-not-found` is accepted).

| Status | Body |
| --- | --- |
| 200 | `{"ok":true,"cloudinary":"deleted"\|"skipped_not_configured"\|"failed","images","imagesSkipped","posts","comments","reposts","messages","notifications","reactions","friendships","blocks","feedExclusions","trips","twinPairs","twinShots"}` (numbers) |
| 401 | `{"error":"requires_recent_login"}` (sign in again) or `{"error":"unauthenticated"}` |
| 409 | `{"error":"owns_trips"}`: transfer or close the owned trips first; nothing was deleted |
| 405 / 429 | `method_not_allowed` / `rate_limited` (over 5 calls a minute) |
| 503 | `{"error":"incomplete"}`: a Firestore step failed; call again to resume |

Order (`src/account-deletion.js`):

1. **Cloudinary** (needs `imagePublicId` before the posts go): delete the posts' public ids (batches of
   ≤ 100) and everything under `lokap/posts/<uid>/`, `lokap/avatars/<uid>/`, `lokap/history/<uid>/` and
   `lokap/reshoot/<uid>/` (Admin API, basic auth,
   `invalidate=true`). A post id is chosen by its author and rules only check that `imagePublicId` ends
   with it, so ids in another user's folder or named `avatar_*` are skipped (`imagesSkipped`). Trip photos
   come from `trips/*/uploads` reserved in the user's name, never by folder: the folder is shared. A
   Cloudinary failure is reported as `"failed"` and does not stop the rest.
2. `posts` where `authorId == uid`: every subcollection except `reports`, then the post.
3. The user's comments (group `comments`, `authorId`), reposts (group `reposts`, `uid` + `createdAt` desc),
   messages they sent (`conversations` with `members` array-contains uid → `messages` where `senderId`),
   notifications they caused in other inboxes (group `notifications`, `actorId`), and their reactions
   (`posts` where `reactions.<uid>` in the 6 rule emojis → field deleted).
4. `friendships` with `users` array-contains uid: accepted → friend's `friendCount` − 1 (never below 0) in
   the same transaction as the delete; pending → delete. `blocks` (both directions), `feedExclusions`,
   `friendChanges/<uid>`. Trip data: `tripInvites` from or to the user, `kept` and `receipts`, then for each
   `tripUsers/<uid>/trips` entry the user's tenures (photos, grants, requests), the grants and requests tied to
   them in other tenures, covers showing the user's photos (with print consents), `ballots`, `words`, `printRequests` addressed to the user, `uploads`, `transfers`, `joinRequests`, `members`, and that index entry last.
5. City data (Đợt 4): the user's history copies (group `history`, `authorId`) with the reports others filed
   on them; reports the user filed (group `historyReports`, `reporterId`, plus one pass over the group by
   document id for reports written before that field existed); `reshootRequests` the user sent (`fromId`)
   or received (`toId`) with both replies (unreadable once the friendship is gone; the friend's reply image
   stays in the friend's folder, as when a request is withdrawn); `cityQuota/<uid>`.
6. Every subcollection of `users/<uid>` (private, devices, notifications, chatPreferences, quota…), then
   one transaction: delete `usernames/*` pointing to the uid and `users/<uid>`, write
   `deletedAccounts/<uid>` `{deletedAt: serverTimestamp}`.
7. `auth.deleteUser(uid)`.

**Kept on purpose:** landmarks the user created (others' photos are tagged to them, `createdBy` keeps
the uid) and place profiles they edited as a reviewer (`updatedBy`, `changes/*.by`); closed trips, their stages and other members' photos; report ballots (`posts/*/reports/*`, `landmarks/*/reports/*`, including ballots under the
user's deleted posts, as in the app's `deletePostTree`). Replies sent by the other person retain their text, but lose `replyTo` when it quotes the deleted user's photo,
including old embedded URLs and captions. **Not touched:** the `conversations/<pair>` document (members, readAt), the user's `votes` on other people's comments,
the uid inside friends' `viewerIds` and their posts' `notificationReceipts/<uid>`, `pushDeliveries`
receipts (no contents) and Cloudinary images counted in `imagesSkipped`.

Firestore indexes the queries need (`test/account-deletion.test.js` checks the query shapes):
collection-group single-field indexes on `comments.authorId`, `notifications.actorId`, `history.authorId`
and `historyReports.reporterId`; the existing composite `reposts (uid ASC, createdAt DESC)` collection
group; everything else (including the `historyReports` pass by name) uses automatic
single-field indexes. Until they are deployed those steps fail with 503 `incomplete`.

**TwinShot (Đợt 5)** runs between `friendships` and `blocks` (step `twinShot`). Shots
(`twinPairs/<p>/sessions/<s>/shots/<uid>`) have no owner field, so they are found through `twinPairs` with
`members` array-contains uid (automatic index): every session (paged) gets `shots/<uid>` deleted
(`twinShots` counts those that existed). A pair still `invited` or `active` is ended in a transaction
(`status: ended`, `endedAt` server time, `endedBy` uid, `endReason: unfriended`, as after an unfriend);
the partner's `twinActive` lock is deleted only while it still points at that pair and generation.
Then `twinActive/<uid>` and `twinClock/<uid>`. Step 1 also deletes everything under
`lokap/twinshot/<uid>/` (counted in `images`). Kept: the partner's shots, sessions, and `journal/*`
entries (references only; closed with the pair).

A large account may not finish within 60 s; the page then shows "Chưa xoá xong" and the next click
resumes. Each run costs roughly one read and one write per deleted document (Spark: 50,000 reads and
20,000 deletes a day).

### `GET /api/web-config`

200 `{"apiKey","authDomain","projectId"}` (public client values, cached 5 minutes), 503
`{"error":"not_configured"}` when `FIREBASE_WEB_API_KEY` or the service account's `project_id` is
missing, 405 for other methods.

### Page `/xoa-tai-khoan`

`public/xoa-tai-khoan.html` and `public/xoa-tai-khoan.js` (Vietnamese). Lists what is deleted and
kept, signs in with email/password or Google (Firebase JS SDK 13.5.0 modular build from
`www.gstatic.com`, session kept only in the tab), asks for the checkbox plus the username or `XOA`,
calls `/api/delete-account` with a fresh ID token, shows the counts and signs out. On
`requires_recent_login` it signs out and asks to sign in again; on 503/timeouts it asks to click again.
`vercel.json` sends a Content-Security-Policy, `X-Frame-Options: DENY` and `nosniff` for this page;
a custom `FIREBASE_AUTH_DOMAIN` must be added to its `frame-src`. Vercel serves `public/` as the
static output of this project (that is why `public/.gitkeep` exists) and `cleanUrls` maps
`/xoa-tai-khoan` to the `.html` file.

### Manual steps in the consoles (the team does these by hand)

1. Firebase Console → Project settings → General → *Add app* → **Web** (no Hosting) → copy `apiKey`
   into `FIREBASE_WEB_API_KEY`. If that key has restrictions in Google Cloud Console → Credentials,
   allow the referrer `https://lokap-push.vercel.app/*` and the Identity Toolkit, Token Service and
   Cloud Firestore APIs.
2. Firebase Console → Authentication → Settings → **Authorized domains** → add `lokap-push.vercel.app`
   (the production domain). Without it the Google button fails with `auth/unauthorized-domain`.
3. Deploy the collection-group indexes above (from `Lokap/firebase`) before using delete-account.
4. Cloudinary Console → Settings → Upload → Upload presets → the app's preset → **Signing mode: Signed**,
   but only **after every phone runs the new APK** that asks `/api/sign-upload` first. Old APKs upload
   unsigned and would fail once the preset is Signed. After the switch nobody can upload with only the
   preset name, into another user's folder, or over an existing image.
5. Check after deploying: `curl -s -o /dev/null -w '%{http_code}\n'` on `/api/sign-upload` and
   `/api/delete-account` prints **405** (GET), `/api/web-config` prints **200** (503 = key missing) and
   `/xoa-tai-khoan` prints **200**.

## Deployment on Blaze

The project must use the Firebase **Blaze** plan with billing enabled before
deploying Functions. The project `lokap-1933c` was checked on 2026-11-19 and had
billing disabled; this code does not enable billing or deploy itself.

Use Node.js 22 and run from `Lokap/firebase`:

```sh
npm ci
npm --prefix functions ci
npm run test:push
npm test
npm run deploy:push -- --project lokap-1933c
```

The deploy command includes the private device rules and a TTL policy on
`pushDeliveries.expireAt` to clean server delivery receipts after seven days.
It preserves existing index definitions. The deployed service account needs
Firestore access and permission to send Firebase Cloud Messaging messages
(`cloudmessaging.messages.create`); the Firebase default runtime identity normally
has these permissions. No service-account key belongs in the Android app or repo.

For rules-only deployment before billing is enabled:

```sh
npx firebase deploy --only firestore:rules --project lokap-1933c
```

## Android contract

The app writes `users/{uid}/devices/{installationId}` after verified sign-in and
profile completion. The document has exactly these fields:

```js
{
  token: "FCM registration token",
  platform: "android",
  enabled: true, // actual Android notification permission state
  updatedAt: serverTimestamp()
}
```

The owner alone can read or remove their registration. Creation and updates require
a verified account, an existing profile and a server timestamp. Tokens rotate and
must be refreshed; remove the account/device association on sign-out. The app rewrites
the document on every sign-in and app resume; a device whose `updatedAt` is more than
60 days old gets no pushes (its document is kept, and opening the app resumes them).

FCM uses data-only messages with `android.priority = "high"` and at most 24 hours
remaining TTL. The payload contains only string fields:
`recipientId`, `notificationId`, `type`, `title`, `body`, and optionally
`conversationId` / `postId`. The Android service must check the active account
against `recipientId` **before** posting a local notification. Stable notification
IDs let Android replace or suppress duplicate deliveries. This matches the
project's Firebase BoM 34.x / legacy `onMessageReceived` integration.

Message previews use generic Vietnamese copy; private message/comment contents
are never copied into FCM. `COMMENT` follows `notifyReactions`, `FRIEND_ACCEPTED`
follows `notifyFriendRequests`, and `POST_HIDDEN` stays enabled. `TWINSHOT_INVITE`,
`TWINSHOT_SCHEDULE` and `TWINSHOT_READY` follow `notifyMessages` and, like `POST_HIDDEN`,
carry a fixed body with no sender name (no activity, mode, message or image), title `TwinShot`.
Other types use their corresponding existing preference. Deleted, read, expired and blocked-user
notifications are skipped. Only enabled Android registrations refreshed within the
last 60 days receive pushes.

## Reliability and verification

- FCM failures retry; successful token hashes are checkpointed so partial retries
  target only unfinished recipients.
- Expired tokens are removed only if the stored token still matches the failed
  token, preserving concurrent refreshes.
- A server-only lease prevents simultaneous processing of the same event.
- FCM acknowledgement and Firestore checkpoints cannot be one atomic transaction.
  A crash in between can still produce a duplicate; the Android notification ID
  is the final deduplication boundary.
- Emulator execution always skips real FCM sends. Node tests exercise dispatch,
  preferences, retries, leases and cleanup. Rules tests verify private registrations.

After deploying, sign in on a physical Android device, grant notifications, and
confirm its `devices` document has `enabled: true`. Send a message from a second
account while the recipient is at Home or has the screen locked, then tap the
notification and verify the conversation opens. Also test permission denial,
disabled notification categories, token refresh and account switching. Android
"Force stop" prevents delivery until the user opens the app again.

Do not use Firebase Console notification composer to validate the account guard:
its notification payload can be rendered by Android directly. Test this trigger's
data-only payload using an actual app event.
