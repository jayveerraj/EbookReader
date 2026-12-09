# eBook Reader

A simple eBook reader for Android. It only shows EPUB books; it doesn't edit them.

## Features

- Opens EPUB 2 and EPUB 3 books from the phone with the **Open book** button, or from other apps with **Open with** or **Share**
- Chapters scroll from top to bottom, with buttons for the previous and next chapter
- Tap the page to hide the bars and read full screen
- Table of contents: tap an entry to jump to it, or tap the chapter number at the bottom
- Text size (A− / A+), Light, Paper, Sepia and Dark themes, and line spacing, remembered between sessions. Paper is a warm off-white, low-glare page
- Links inside the book work; links to websites do nothing
- Recent books with title, author and chapter, each reopening where you left off

## Privacy

No ads, no analytics, no tracking and no logging.

- The app has **no internet permission**, so it can't send anything anywhere. The build removes that permission even if a library asks for it.
- Books are shown in Android's built-in WebView with JavaScript, file access and Safe Browsing turned off. Every file is served from inside the book; any other address gets an empty answer. WebView usage statistics are turned off too.
- No third-party EPUB library is used. Books are read with Java's built-in zip support and Android's XML parser, with limits against damaged or malicious files.
- The app only reads the books you open. It doesn't ask for storage permission.
- The recent books list, reading positions and settings are stored only in the app's own storage. Remove a book with ✕, or use **Clear recent books**. Removing a book also gives up the app's access to it.
- Android backup and device-to-device transfer are turned off.
- If a book can't be read directly, the app makes a temporary private copy, deleted when the book is closed (or the next time the app starts).
- Only `content://` links are accepted from other apps, never direct file paths.

## Limitations

- Only EPUB. MOBI, AZW, FB2 and PDF aren't supported.
- Books with DRM (for example Adobe DRM from shops and libraries) can't be opened.
- Books are shown as scrolling chapters. Fixed-layout books (comics, picture books) may not look right.
- Books that need JavaScript, audio or video won't fully work.
- Books opened with **Open with** or **Share** only appear under Recent when the sending app allows lasting access. Books picked with **Open book** always do.

## Download / build

The app is built by GitHub Actions ([`.github/workflows/android.yml`](.github/workflows/android.yml)) on every push to `main`, or manually from the **Actions** tab (**Android Build** → **Run workflow**).
Only a signed release build is made: minified, without logging, and not debuggable. No debug or unsigned APK is ever built; the build fails if the key is missing.
It is signed with the eBook Reader release key, stored only as GitHub Actions secrets (`EBOOKREADER_KEYSTORE_BASE64`, `EBOOKREADER_KEYSTORE_PASSWORD`, `EBOOKREADER_KEY_ALIAS`), so every new build installs as an update and keeps your recent books.
Download the `EbookReader-release` artifact from the workflow run, unzip it and install `app-release.apk` on the phone.

## License

GPL-3.0, see [LICENSE](LICENSE).
