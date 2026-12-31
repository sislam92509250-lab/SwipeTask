# SwipeTask for Android

Use SwipeTask to keep a private list of tasks and schedule reminders. The app runs offline on Android 8.0 or later. It starts empty. The screenshots below use test data.

<p>
  <img src="docs/list.png" width="30%" alt="Light task list with sample tasks">
  <img src="docs/swipe.png" width="30%" alt="Right swipe showing Done and Snooze">
  <img src="docs/dark.png" width="30%" alt="AMOLED dark mode">
</p>

## Try it on your phone

1. Open the supplied APK on Android. If the system asks, allow installation for the app you used to open this file. You can switch that permission off again after installation.
2. Open **Settings** using the gear. Set **Notifications** to **On**. If **Alarm timing** says **Approximate**, tap **Allow exact**, grant **Alarms & reminders**, then return to SwipeTask.
3. Tap **New task**, type a title and tap **Add task** or the keyboard Done key. A category and date are optional. The first category is Inbox.
4. To test an alert, add a task with **Choose date and time** a few minutes from now. Lock the screen. Expand the notification and tap **Snooze** or **Done**.
5. In the app, swipe a card **right** to reveal the two actions. The circle and alarm icon also work with a tap. Tap the middle of the card to edit it. A deleted task can be restored with **Undo** for three seconds.

The supplied APK uses a one-time test certificate. A different signing key requires a new installation. **Export your JSON before uninstalling or replacing this build.** Uninstalling removes the private database. For updates you control, build from this source with your own signing key and keep it safe.

### Where things are

- **Filters** scroll horizontally. All shows open tasks including overdue and undated items. Today shows open items dated today. Upcoming starts tomorrow. Completed holds finished tasks. Tap a checked circle to reopen a task.
- **Categories** are after Completed in the filter row. Use the four-square icon to add, rename or recolor them. Deleting a custom category moves its tasks to the first category. The four built-in categories stay available.
- **Snooze** offers 10 minutes, 30 minutes, one hour, tomorrow at 9 AM local time, a duration in minutes or a chosen date and time. The notification button uses the task override if set, then the global default of 10 minutes. Change this in Settings.
- **Settings** has System, Light and AMOLED dark themes. Dark uses pure black for the background.
- **Export JSON** saves a readable file through Android's file picker. Pick a local folder for a fully offline copy. Keep the file private because it includes notes. **Import JSON** checks the file and asks before replacing all data. The file size limit is 16 MiB. Import replaces the current list and settings in one SQLite transaction.

## Build it from the source

Use a current Android Studio with JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Extract the ZIP. Open the **SwipeTask** folder containing `settings.gradle`. Wait for the initial Gradle sync, select the **app** run configuration, pick an Android phone or emulator, and press **Run**. The first build and the first test run download dependencies.

For a terminal build, set ANDROID_HOME to the Android SDK and use the included wrapper from that same folder.

| Goal | Windows PowerShell | macOS or Linux |
| --- | --- | --- |
| Installable debug APK | `.\gradlew.bat assembleDebug` | `./gradlew assembleDebug` |
| Automated tests | `.\gradlew.bat testDebugUnitTest` | `./gradlew testDebugUnitTest` |
| Optimized unsigned APK | `.\gradlew.bat assembleRelease` | `./gradlew assembleRelease` |

The debug file is at `app/build/outputs/apk/debug/app-debug.apk`. For a personal release, use Android Studio's **Generate Signed Bundle / APK** action, choose **APK**, create or select a private keystore and choose **release**. Keep passwords and the keystore outside the repository. The project deliberately contains no private signing key.

## Read the implementation step by step

Kotlin and Jetpack Compose fit this Android-first project because they can use the phone's native alarm and notification APIs directly. A single application module keeps the build and navigation small. Open `app/src/main/java/dev/swipetask/` and follow these files in order.

| Step | Files | What to look for |
| --- | --- | --- |
| 1 | Data.kt | Room maps categories, tasks and settings to SQLite. A task has a category ID, title, note, optional due time, optional snooze override, status, creation time and delivery flag. Times are Unix milliseconds. |
| 2 | TaskList.kt and Dates.kt | The list sorts open tasks by due time. A horizontal drag moves the foreground card from 0 to 158 dp, revealing Done and Snooze. Release past 40% or fling right to keep it open. |
| 3 | Editors.kt and SettingsSheet.kt | Forms, category colors, time pickers, snooze options, themes and JSON controls. |
| 4 | Store.kt | One serialized writer handles app and notification changes on an IO thread. Room commits each change before the UI receives a fresh snapshot. |
| 5 | Reminders.kt | AlarmManager wakes the receiver for the earliest pending time. The receiver posts all due tasks, checks the identity of notification actions and schedules the next time. |
| 6 | Backup.kt | Versioned JSON encoding, validation before replacement, and checks for missing categories and duplicate IDs. |
| 7 | MainActivity.kt, SwipeTask.kt and Design.kt | Activity lifecycle, permissions, screens, gesture feedback, icons and theme colors. |

The manifest declares permissions and the receiver. Resources contain the launcher and notification icons. The version 1 database schema is in `app/schemas/`. Tests are in `app/src/test/java/dev/swipetask/`.

### Dependencies

The project pins Gradle 8.14.3, Android Gradle Plugin 8.11.1, Kotlin 2.1.21 and KSP 2.1.21-2.0.1. The Compose BOM is 2025.06.01. The app uses Material 3, Compose UI and Foundation, Activity Compose, Lifecycle Compose, Room 2.7.2 and Kotlin coroutines. Room's compiler runs at build time. JUnit, Robolectric and Compose test tooling are limited to tests and debug builds. Release builds use R8 and resource shrinking.

### Battery and reminders

- The app requests no internet or wake-lock permission. It has no account, analytics, ads, periodic work or background service for checking time.
- One one-shot alarm covers the next deadline. Tasks due together are handled in the same pass. Editing, completing, snoozing or deleting a task recalculates the next alarm. The visible list refreshes its time labels at the next due time or midnight while the app is open.
- Exact scheduling uses `setExactAndAllowWhileIdle` when permitted. Otherwise SwipeTask uses `setAndAllowWhileIdle` and shows that delivery may be late. Android can limit closely spaced alarms while idle. Notification access and exact alarm access are separate settings.
- After reboot, pending reminders are rebuilt from SQLite after the first unlock. Open the app again after a system **Force stop** or a change to alarm permissions. The tasks stay in SQLite. Android can cancel pending alarms when the app is stopped or special access is revoked.
- Due times are saved as instants. They appear in the phone's current time zone. Reminders for past times that have already been delivered are not replayed on every launch.

See Android's guides to [scheduling alarms](https://developer.android.com/develop/background-work/services/alarms), [notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission) and [the stopped state](https://developer.android.com/about/versions/15/behavior-changes-all#package-stopped-state).

## Automated checks

The project includes ten tests using Robolectric on a simulated Android 15 environment.

- Three Compose tests cover task creation, swipe and snooze, completion and reopening, filters, changing themes, category creation, editing, deletion and Undo.
- Seven storage and reminder tests cover database reopening, category reassignment, JSON round trips, invalid imports, transaction rollback, alarm selection, rescheduling after a simulated boot, fallback timing, notification actions and stale actions.

## Checks on a real phone

The host tests simulate Android. Check the following on the target device before relying on reminders.

1. Give the app both permissions and repeat the lock-screen test above with airplane mode enabled.
2. Schedule a second task, reboot before its due time, unlock once, and verify that the reminder appears. Confirm that Done removes the pending task and Snooze sets the new time.
3. Export a backup, add a temporary task and import the previous file. Confirm that the temporary task disappears and the saved categories and settings return.
4. If you need performance measurements, use Android Studio on a physical phone to check cold startup, frame times during a swipe and idle power consumption. Sub-second startup and 60 fps are design targets.
