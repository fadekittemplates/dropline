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

## Decisions
- Built on GitHub Actions: the Claude workspace can't reach Google's Maven or Gradle servers.
- Signing key keystore/dropline.jks (password in app/build.gradle.kts) is committed to the private repo, so every build updates the installed app. Replace it before publishing anywhere public.
- Free AI: Gemini's free API has no image-generation quota (verified Dec 2026), so images come from Pollinations (free key, or the keyless legacy endpoint).
- Graph API v26.0 (MetaClient.VERSION).
- YouTube and TikTok are postponed: both force private visibility for unaudited API apps.

## Not verified yet
- Nothing has been compiled or run yet (first CI run pending).
- Real posting from the phone, IG resumable reels upload, the FB reels flow and Pollinations output quality are untested against live services. Only the fake-server tests cover them.
- Exact-alarm behaviour on aggressive OEM battery savers.

## Next
- First CI build: fix any compile errors, then install on the user's phone and do a live test post.
- Later: YouTube Shorts, TikTok, carousel posts, editing a scheduled post.
