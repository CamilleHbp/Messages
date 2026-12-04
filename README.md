# Messages

[![VirusTotal](https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/an1ndra/Messages/main/.github/virustotal.json)](https://github.com/an1ndra/Messages/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/an1ndra/Messages/total?label=Downloads&logo=github)](https://github.com/an1ndra/Messages/releases)
[![License](https://img.shields.io/github/license/an1ndra/Messages?label=License)](LICENSE)

Simple, private SMS messaging. Offline-first, no ads, no tracking.

Built with **Kotlin + Jetpack Compose + Material 3 (M3)**. No internet permission — everything is local SMS + local database.

## ⚠️ Keep Android Open — Important

> **Unless you oppose it, Google will lock down Android in 2027** — silencing independent
> developers, F-Droid, and open-source distribution worldwide, with no opt-out [keepandroidopen.org](https://keepandroidopen.org).

## Features

- **Real SMS + MMS**: Send/receive SMS with multi-SIM support; imports and displays MMS (text + photos) from the system provider
- **Google Messages UI**: Material 3 design, dark/light themes, conversation avatars, animated message bubbles
- **Backup & Restore**: PIN-encrypted backup/restore with a chosen save location (including external SD cards)
- **Message Management**: Pin, archive, delete, block numbers, trash with 30-day auto-purge
- **Drafts**: Auto-save drafts, restore on conversation open
- **Scheduled Messages**: Long-press send to schedule messages with DatePicker + TimePicker
- **Quick Reply**: Reply directly from notifications
- **Message Lock**: Biometric-protect sensitive messages
- **OTP Highlighting**: One-time passwords automatically highlighted in blue
- **Contact Photos**: Loads real contact profile pictures
- **Delayed Sending**: Configurable delay before sending messages
- **Work Profile Contacts**: Search contacts in both the personal and work (managed) profile; work contacts are shown with a briefcase badge in the picker, home list, and chat header
- **Accessibility Mode**: TalkBack descriptions, high-contrast themes, larger text and touch targets, and reduced motion

## Screenshots

| Conversations | Chat | Contact details | Reactions |
|---|---|---|---|
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01-home.png" alt="Conversations" width="160" height="356"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03-chat.png" alt="Chat" width="160" height="356"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/04-contact.png" alt="Contact details" width="160" height="356"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05-reaction.png" alt="Reactions" width="160" height="356"> |

| Typing | SIM switcher | Settings | New chat |
|---|---|---|---|
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/06-typing.png" alt="Typing" width="160" height="356"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/07-sim-switcher.png" alt="SIM switcher" width="160" height="356"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02-settings.png" alt="Settings" width="160" height="356"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/08-new-chat.png" alt="New chat" width="160" height="356"> |

## Download

### GitHub Releases
<a href="https://github.com/an1ndra/Messages/releases/latest"><img src="docs/get-it-on-github.png" alt="Get it on GitHub" height="80"></a>

Download the latest APK directly from [GitHub Releases](https://github.com/an1ndra/Messages/releases/latest) — no store account needed. Every release is scanned with VirusTotal (report posted on the release page).

### F-Droid
<a href="https://f-droid.org/en/packages/com.anindra.messages/"><img src="docs/get-it-on-fdroid.png" alt="Get it on F-Droid" height="80"></a>

F-Droid builds the app from source and signs it with the F-Droid project key.

## Requirements

- Android 10 (API 29) or higher
- SMS/MMS permissions (send, receive, read, MMS/WAP push)
- Contact permission (READ_CONTACTS)
- Notification permission (Android 13+), phone state (dual-SIM), and photo access (attachments)
- No internet permission

## Technical Details

- **Package**: `com.anindra.messages`
- **Min SDK**: 29 (Android 10)
- **Compile / Target SDK**: 36 (Android 16)
- **Database**: SQLite with Flow-based reactive queries
- **Architecture**: Single-Activity, manual `navRoute` state (no Navigation-Compose)

## License

This project is licensed under the GNU General Public License v3.0 - see the [LICENSE](LICENSE) file for details.

## Contributing

See [docs/Developer.md](docs/Developer.md) for development setup instructions.

## Credits

Picture MMS submission follows [Fossify Messages](https://github.com/FossifyOrg/Messages) and its [mmslib 1.0.1](https://github.com/FossifyOrg/MmsLib/tree/ebfbb30d616631eca86f9cd257f627bdb636c1c2). The Kotlin implementation adapts the send-request header order, phone-address encoding, and multipart attachment naming from the [Apache-2.0-licensed work](app/src/main/assets/licenses/Fossify-mmslib.txt) of Jacob Klinker and the mmslib contributors. The app lets the carrier supply the sender from the selected SIM, following [Anindra’s upstream MMS compatibility fix](https://github.com/an1ndra/Messages/commit/215171e5065f2c252101515943adad6ffdbb9e68).

[Fossify Messages](https://github.com/FossifyOrg/Messages/tree/314d2322498ecb1c0c3b7223b8aa61901a251a80) also inspired the SMS segment counter, message-specific notification deletion, SIM-aware replies, and support for multiple incoming pictures. Its MMS filtering, attachment backups, multi-photo sending, group format choice, and audio player also informed the corresponding features here. Its send-error explanations, scheduled attachments, contact cards, video attachments, and SMS character simplification informed the corresponding features as well. This fork also drew on Fossify’s notification visibility settings, scheduled-message editor, vCard sharing, image-size controls, and [SMS failure descriptions and their translations](https://github.com/FossifyOrg/Messages/blob/314d2322498ecb1c0c3b7223b8aa61901a251a80/app/src/main/kotlin/org/fossify/messages/messaging/SendingErrors.kt).

Per-chat notification sounds, unknown-sender screening, chat transcripts, blocked-keyword file exchange, and chosen-chat shortcuts were inspired by [Fossify Messages](https://github.com/FossifyOrg/Messages/tree/314d2322498ecb1c0c3b7223b8aa61901a251a80).

The portable MMS attachment backups, outgoing video picker, blocked-number file exchange, archive reply preference, and optional long-text MMS delivery draw on [Fossify Messages](https://github.com/FossifyOrg/Messages/tree/314d2322498ecb1c0c3b7223b8aa61901a251a80). The blocked-number text format is compatible with the [Fossify Commons importer](https://github.com/FossifyOrg/Commons/blob/0494b50f8330549aaf5d369c609467109992294c/commons/src/main/kotlin/org/fossify/commons/helpers/BlockedNumbersImporter.kt).

## License

This project is licensed under the GNU General Public License v3.0 - see the [LICENSE](LICENSE) file for details.

## Contributing

See [docs/Developer.md](docs/Developer.md) for development setup instructions.
