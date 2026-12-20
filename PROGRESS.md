# Dropline: progress

Android app (Kotlin + Jetpack Compose) that schedules videos and photos to Instagram and Facebook Pages, with AI captions and an "AI remake" of past posts. It is for the user's own other pages. Started 2026-12-20.

## Built
- Accounts: paste a user or Page token, then "Find my Pages" (/me/accounts, falling back to /me). Stores page id, IG user id and the Page token on the phone (app-private storage, not encrypted).
- New post: pick a video or photo (Android photo picker), caption, AI caption (Gemini looks at a frame and the user's hint), platforms, FB as Reel or as a normal video, date and time or post now.
- AI remake: list recent IG media, pick one, Gemini (vision) writes an image prompt and caption, Pollinations draws a 1080x1350 image, edit or regenerate, schedule.
- Posting: IG Reels via resumable upload (rupload ig-api-upload); IG images via an unpublished FB Page photo URL; FB Reels (video_reels start, rupload, finish); FB video (graph-video /videos); FB photo (/photos).
- Scheduling: exact alarm, then an expedited WorkManager job (needs network, foreground dataSync). Boot, update and exact-alarm-permission changes reschedule everything. Overdue posts go out right away.
- Queue screen: status, per-platform errors, Retry (pending platforms only, never double-posts), Delete.
- Notifications on success or failure.
- Tests (JVM, MockWebServer): MetaClientTest (8), AiClientTest (7), PublisherTest (6).
- CI: .github/workflows/build.yml runs the tests, then assembleRelease, then uploads the artifact and a GitHub release with the APK.

## v2 changes (2026-12-20, second session)
- Instagram and Facebook are picked separately on each post (PostJob.igAccountId / fbAccountId; old jobs with accountId still load).
- Account kinds: FACEBOOK_PAGE (Page token, Instagram optional) and INSTAGRAM_ONLY (Instagram Login token, graph.instagram.com). Instagram-only media goes via a temporary Litterbox link (24h), because resumable upload needs Facebook Login. Tokens auto-refresh when more than 5 days old (TokenKeeper).
- In-app updates: Updater checks api.github.com/repos/fadekittemplates/dropline/releases/latest, compares v1.0.N with versionCode, downloads the APK to cache, then FileProvider and the system installer. Auto-check on launch plus a Settings button.
- Repo going public for the update check, so the signing key moved to the KEYSTORE_B64 secret and the key was regenerated (the old one was in git history). 1.0.3 must be uninstalled once.

## Decisions
- Built on GitHub Actions: the Claude workspace can't reach Google's Maven or Gradle servers.
- Signing key: secret KEYSTORE_B64 (the user keeps a copy of dropline-signing-key.jks in Downloads\dropline-secret). Password is in app/build.gradle.kts, which is harmless without the file. Losing the key means users have to uninstall to update.
- Free AI: Gemini's free API has no image-generation quota (verified Dec 2026), so images come from Pollinations (free key, or the keyless legacy endpoint).
- Graph API v26.0 (MetaClient.VERSION).
- YouTube and TikTok are postponed: both force private visibility for unaudited API apps.

## Status (2026-12-20)
- Repo: github.com/fadekittemplates/dropline (private). CI run #3 green: 21/21 unit tests pass, signed APK built. Release v1.0.3, Dropline-1.0.3.apk (7.2 MB, sha256 6575a7ca...) sent to the user in chat, plus a copy in Downloads.
- Edit flow used: Claude edits files in the GitHub web editor (fetch raw, replace, insertText, commit), and each push builds a new release.

## Not verified yet
- Not yet installed or run on a real phone.
- Litterbox links being accepted by Instagram, and Instagram Login publishing in general, are not verified live.
- Real posting from the phone, IG resumable reels upload, the FB reels flow and Pollinations output quality are untested against live services. Only the fake-server tests cover them.
- Exact-alarm behaviour on aggressive OEM battery savers.

## Next
- Install on the phone, add an account, and do a live test post (video + photo, IG + FB), then fix whatever breaks.
- Later: YouTube Shorts, TikTok, carousel posts, editing a scheduled post.
