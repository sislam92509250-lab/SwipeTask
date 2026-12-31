# SwipeTask 1.1 for Android

SwipeTask is an offline task list for Android 8.0 and later. It starts empty. These screenshots use sample data. See [the 1.1 file list](CHANGES.md) for the exact GitHub changes.

<p>
  <img src="docs/list.png" width="31%" alt="Light task list with a weekly reminder">
  <img src="docs/swipe.png" width="31%" alt="Swipe right to reveal Done and Snooze">
  <img src="docs/dark.png" width="31%" alt="AMOLED dark mode">
</p>
<p>
  <img src="docs/editor.png" width="31%" alt="Weekend loop with five times">
  <img src="docs/settings.png" width="31%" alt="Font size, weight and category settings">
  <img src="docs/completed.png" width="31%" alt="Two completed tasks selected">
</p>

## Upgrade and enable reminders

1. In 1.0, use **Settings → Export JSON** for a backup. Install **SwipeTask-1.1.apk** over the supplied 1.0 APK. Keep the existing installation in place. Uninstalling erases local data.
2. Open the app. Room upgrades the database to version 2 on first use. Existing tasks keep their IDs, categories, times, snooze preferences and completion state. They use **Once** until you change them.
3. In **Settings**, turn on **Notifications**. If **Alarm timing** says **Paused**, tap **Allow exact** and grant **Alarms & reminders**. Return to the app. Reminders pause while either permission is unavailable.

The two supplied APKs use the same test signing certificate and application ID. An independently signed build needs its original signing key for an in-place upgrade. The ZIP contains no signing key.

## Set a reminder

- Tap **New task** or tap the middle of a card to edit. **Once** supports an optional date and time.
- Choose **Custom Loop** and tap weekdays from Saturday through Friday. Use **Add time** on each day or **Add time to all selected days** for a shared time. For example, set Saturday to 10 AM and 6 PM, then Sunday to 9 AM, 2 PM and 8 PM. Tap a time chip to remove it. Each selected day needs at least one time. Duplicate times count once.
- Swipe right or expand the notification. **Done** completes the current occurrence and keeps the loop active. The app records the last completed occurrence without adding a completed task for each repeat. **Snooze** moves just that alert. A regular slot can still fire before a snooze expires.
- The notification uses the task's snooze override or the global default of 10 minutes. In the app, pick a duration, tomorrow at 9 AM or a specific date and time.

## Organize tasks

- Scroll the filter row to see categories. Open **Settings → Manage categories** or the four-square icon to add, rename, recolor or delete categories. Removing a category moves its tasks to the original Inbox category if available. Removing Inbox or deleting a category after Inbox is gone leaves its tasks **Uncategorized**.
- In **Completed**, tap a check mark to reopen a task. To delete a subset, tap **Select**, check individual rows or use **Select All**, then tap **Delete**. **Clear All Completed** removes the full completed list. Both actions require confirmation. Active loops stay in the list of open tasks.
- Choose System, Light or AMOLED dark. Font size offers Compact, Default and Large. Weight offers Normal, Medium, SemiBold and Bold. The initial style is Default with SemiBold. The device keeps these text preferences in SharedPreferences.
- **Export JSON** saves a plain-text copy of tasks, notes, schedules, categories, theme and snooze settings. Keep it private. **Import JSON** accepts v1 and v2 backups up to 16 MiB and asks for confirmation before replacing the data in one transaction. Font settings stay on this device.

## Build it from the source

Use a current Android Studio with JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Extract the ZIP. Open the **SwipeTask** folder containing `settings.gradle`. Wait for the initial Gradle sync, select the **app** run configuration, pick an Android phone or emulator, and press **Run**. The first build and the first test run download dependencies.

For a terminal build, set ANDROID_HOME to the Android SDK and use the included wrapper from that same folder.

| Goal | Windows PowerShell | macOS or Linux |
| --- | --- | --- |
| Installable debug APK | `.\gradlew.bat assembleDebug` | `./gradlew assembleDebug` |
| Automated tests | `.\gradlew.bat testDebugUnitTest` | `./gradlew testDebugUnitTest` |
| Optimized unsigned APK | `.\gradlew.bat assembleRelease` | `./gradlew assembleRelease` |

The debug file is at `app/build/outputs/apk/debug/app-debug.apk`. For a personal release, use Android Studio's **Generate Signed Bundle / APK** action, choose **APK**, create or select a private keystore and choose **release**. Keep passwords and the keystore outside the repository. The project deliberately contains no private signing key.

## Scheduling and storage

- Room stores the weekday, hour and minute of each slot in a validated JSON column on its task. Both exported schemas are in `app/schemas/`. The migration copies v1 rows and makes category references nullable for safe deletion.
- Weekly times follow local wall time. A nonexistent time at a daylight saving change is skipped. A repeated time fires on the first offset. One-time deadlines and snoozes use absolute timestamps.
- The regular schedule and outstanding snoozes share one exact, one-shot AlarmManager alarm per active timed task. The earliest event wins. After delivery, the next regular slot remains scheduled even if the user ignores the notification. A new regular alert replaces the previous unanswered regular alert. After downtime the app catches up with the latest missed regular slot and retains separate snoozes.
- The receiver rebuilds alarms after reboot and first unlock. Reopen SwipeTask after a force stop. Android may delay closely spaced alerts in idle mode. There is no approximate fallback, polling, WorkManager loop, background service, internet access or wake-lock permission.

See Android's guides to [scheduling alarms](https://developer.android.com/develop/background-work/services/alarms), [notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission) and [the stopped state](https://developer.android.com/about/versions/15/behavior-changes-all#package-stopped-state).

## Verification

Run the test command above and `./gradlew lintDebug` from the project folder. The Robolectric tests use simulated Android 15. They cover the v1 migration, backups, weekly boundaries, time zones, overlapping snoozes, notification actions, reboot handling, category reassignment, bulk deletion, gestures, themes and text settings.

For device testing, schedule two nearby slots and snooze the first past the second. Confirm both notifications work independently. Reboot before another slot and unlock once. Check lock-screen delivery and battery use on your target phone.
