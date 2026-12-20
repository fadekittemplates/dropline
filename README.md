# Dropline

An Android app that schedules your videos and photos to Instagram and Facebook. AI can write the captions, and it can remake one of your old posts into a new picture.

## Install
1. On the phone, open the latest release on GitHub (or the APK file Claude sent you) and download `Dropline-1.0.N.apk`.
2. Open it and allow "Install unknown apps" for your browser or file app when Android asks.
3. Updates install over the old version, and your queue is kept.

## First setup (on the phone)
1. **Settings → Add Facebook Page.** Paste a token, tap **Find my Pages**, pick the Page, then Save.
   - The best token is a long-lived **user** token from the Graph API Explorer (with `pages_show_list`, `pages_manage_posts`, `pages_read_engagement`, `instagram_basic`, `instagram_content_publish`). The app then lists every Page you manage and saves each Page's own token.
   - A Page token works too (the one you made for the FadeKit autoposter).
   - Each Page you add has to be one you admin, with its Instagram linked as a professional account.
   **Settings → Add Instagram only** is for an Instagram professional account with no Facebook Page. In the Meta app dashboard: Instagram, then API setup with Instagram login. Add the account as an Instagram tester, accept the invite in Instagram (Settings, Website permissions, Apps and websites), then click **Generate token** and paste it into the app. Dropline renews this token by itself before it expires (60 days).
2. **Notes for the AI:** a line about the account (what it is, the tone, any link to mention).
3. **Allow exact timing** and **Allow notifications** when the app asks.
4. **Battery settings:** set Dropline to *Unrestricted*. Some phones (Xiaomi, Oppo, Vivo, Infinix) kill apps in the background otherwise.
5. **AI keys:**
   - Gemini key: free at https://aistudio.google.com/apikey. This one powers captions and the remake.
   - Pollinations key: optional and free at https://enter.pollinations.ai. Without it, pictures come from the keyless public generator, which is slower and may add a watermark.

## Using it
- **New post:** choose a video or photo, write a caption (or tap *Write caption with AI*), choose which Instagram account and which Facebook Page to post to (either can be "Don't post here", and they don't need to be linked), then pick a date and time or *Post right now*.
- **Updates:** the app checks GitHub when it opens, and in Settings there is **Check for updates**. Tap Update to download and install. The first time, Android asks you to allow Dropline to install apps.
- **AI remake:** load your recent Instagram posts and tap one. AI looks at it and draws a new picture in the same style with a new caption. Edit the description and tap *New picture* to try again, then schedule it.
- **Queue:** shows what's coming up and what has been posted. Use *Retry* on anything that failed; it only re-posts to the platform that failed.

## Limits
- Instagram-only accounts (no Facebook Page): Instagram can't take a direct upload with this login, so at posting time the file is put on a temporary public link (litterbox.catbox.moe, deleted after 24 hours) that Instagram downloads from.
- The phone has to be on with internet at posting time. If it's off, the post goes out when it's back on.
- Instagram allows 50 API posts a day per account. Reels must be 3 seconds to 15 minutes long. Photos must be between 4:5 and 1.91:1.
- YouTube Shorts and TikTok aren't in the app yet. Both keep API uploads private until the app passes their review.

## Build
GitHub Actions (`.github/workflows/build.yml`) runs the unit tests, builds a signed APK and publishes it as a release on every push to `main`. The signing key comes from the `KEYSTORE_B64` repository secret; it is never committed. The repo is public so the app can see new releases; there are no secrets in the code (tokens and keys are typed into the app on the phone).
