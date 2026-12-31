# SwipeTask 1.1 · version code 2

Suggested commit message

```text
Add weekly loops, category management, completed-task cleanup and text settings
```

The Room v1 to v2 migration keeps existing data. The app schedules the next exact alarm for each active timed task, including independent snoozes. The editor supports multiple times per weekday. Both swipe and notification actions operate on individual occurrences. The completed list supports selection and confirmed deletion. The compact interface includes local text settings and both light and AMOLED themes.

## GitHub file list

Paths start at the repository root containing `settings.gradle`. Copy these files into the same paths. Keep the v1 schema. No files were removed.

### Modified (17)

- `README.md`
- `app/build.gradle`
- `app/src/main/java/dev/swipetask/Backup.kt`
- `app/src/main/java/dev/swipetask/Data.kt`
- `app/src/main/java/dev/swipetask/Dates.kt`
- `app/src/main/java/dev/swipetask/Design.kt`
- `app/src/main/java/dev/swipetask/Editors.kt`
- `app/src/main/java/dev/swipetask/Reminders.kt`
- `app/src/main/java/dev/swipetask/SettingsSheet.kt`
- `app/src/main/java/dev/swipetask/Store.kt`
- `app/src/main/java/dev/swipetask/SwipeTask.kt`
- `app/src/main/java/dev/swipetask/TaskList.kt`
- `app/src/test/java/dev/swipetask/StorageTest.kt`
- `app/src/test/java/dev/swipetask/WorkflowTest.kt`
- `docs/dark.png`
- `docs/list.png`
- `docs/swipe.png`

### Added (9)

- `CHANGES.md`
- `app/schemas/dev.swipetask.LocalDatabase/2.json`
- `app/src/main/java/dev/swipetask/LoopEditor.kt`
- `app/src/main/java/dev/swipetask/TextSettings.kt`
- `app/src/main/java/dev/swipetask/WeeklyLoop.kt`
- `app/src/test/java/dev/swipetask/LoopTest.kt`
- `docs/completed.png`
- `docs/editor.png`
- `docs/settings.png`
