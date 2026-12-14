# AA Telegram Mirror

Telegram message notifications for Android Auto, without modifying Telegram.

Since version 12.7.0, Telegram for Android no longer shows message notifications in Android Auto. Telegram still builds its notifications with reply and mark-as-read actions, but its manifest no longer declares Android Auto support, so Android Auto ignores them. See [Telegram-Android#2269](https://github.com/TelegramMessenger/Telegram-Android/pull/2269) for details.

This app reads Telegram's notifications and posts a copy of each chat as its own notification. This app declares Android Auto notification support, so the copies appear in the car. Replies and mark-as-read are sent back through Telegram's own notification actions, and Telegram sends the message.

This app is not affiliated with Telegram.

## Features

- Copies are posted only while Android Auto is connected.
- Voice and quick replies from the car are sent through Telegram.
- Mark as read from the car marks the chat as read in Telegram.
- When Telegram removes a notification, this app removes its copy on the phone.
- Group chats can be turned off on the status screen.
- Notices that someone pinned a message are hidden by default. Only the English wording is recognised.
- Telegram's music player appears in Android Auto as a media app, with the current track and play, pause, next and previous controls. Playback stays in Telegram.
- Supported Telegram packages: `org.telegram.messenger` (Play Store), `org.telegram.messenger.web` (telegram.org) and `org.telegram.messenger.beta`.
- Also mirrors [Nekogram](https://github.com/Nekogram/Nekogram), a Telegram fork that also hides its notifications from Android Auto: `tw.nekomimi.nekogram` and `tw.nekomimi.nekogram.beta`.

## Install

1. Download the APK from [Releases](https://github.com/avwuff/aa-telegram-mirror/releases) and install it.
2. Android 13 and later block notification access for sideloaded apps. Open App info for AA Telegram Mirror, open the ⋮ menu, and select **Allow restricted settings**.
3. Open AA Telegram Mirror and tap **Allow notification access** and **Allow posting notifications**.
4. Android Auto shows notifications only from apps installed from the Play Store, unless unknown sources are allowed. In the Android Auto settings on the phone, tap the version number 10 times to enable developer settings. Then open the ⋮ menu, select **Developer settings**, and turn on **Unknown sources**.

The status screen shows whether Android Auto is connected, how many chats are copied, and a log of recent actions. **Send a test message** posts a sample message to check that the car shows it. **Show group chats** and **Hide pinned-message notices** choose which messages are copied. **Mirror even without Android Auto** turns on copies without a car connection, for testing on the phone.

## Limitations

- Telegram does not include a reply action for some chats. For those chats, Reply in the car only dismisses the copy, and the log records why.
- Android Auto does not remove a message from the car screen when the app that posted it cancels the notification. Copies stay on the car screen until they are dismissed in the car. Notifications from other messaging apps behave the same way.
- The music player shows only the current track. Telegram's playlist can't be browsed from the car.
- The phone shows both Telegram's notification and the copy while Android Auto is connected.

## Build

Requires JDK 21 and the Android SDK (compile SDK 37).

```
./gradlew assembleRelease
```

The release build is signed with the debug key and is intended for sideloading.

## License

Copyright (C) 2026 avwuff

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See [LICENSE](LICENSE) for details.
