# Design spec

How Byturns looks and behaves. Parts marked "to come" are agreed, but not built yet. It follows [Material 3](https://m3.material.io/), Google's design system, in the dense, calm style of Loop Habit Tracker. Loop is a reference for the feel only; no code or artwork is copied.

## Principles

1. Show what is due, and little else. Long lists are the normal case, so space goes to items, not decoration.
2. One hand is enough: the main buttons are at the bottom.
3. Undo, not "are you sure?".
4. Colour is never the only signal. Every colour has a word, icon or shape beside it.

## Layout: compact

- Rows are 48 dp high at least, with a thin line between them. A second line of text appears only when there is something to say, such as "Room 2 of 3".
- The whole tick area is 48 by 48 dp, even though the box drawn is 22 dp.
- Side margins are 12 dp. No cards around lists.
- A list's name has a dot in the list's colour, and on the right its time and progress: "07:00 · 2 of 3".

### Bottom bar

| Tab | What it shows | From |
|---|---|---|
| Today (home) | Overdue, due today, then "Still open this week" | First slice |
| This week | "Any day" (which includes what is still open from earlier days), today and each later day with something due, then what is due every day, as one line per list | First slice |
| Lists | Every checklist and its kind | First slice |
| Review | Stats, and items that keep slipping | To come; hidden until then |

This week becomes **Coming up** once it has Month and Year in it (to come).

A **+** button sits above the bar on the first three tabs: one item, paste a list, or new checklist. The end of each page has enough space for its last row to scroll clear of the button. Screens opened from a tab have a back arrow and no bottom bar.

### Screens

- **Today:** done items collapse to one line per list ("2 done"), which opens on a tap. Done items stay in place until the user leaves the screen, so nothing jumps under the thumb.
- **Collapsing:** on Today and This week, an arrow at the end of a list's name collapses it to its name and count, which always shows. "Collapse all lists" is in the three-dots menu, and becomes "Expand all lists". On This week an arrow collapses only the list under that day, until the day has passed. Each tab remembers its own. Overdue items sit above the lists, so collapsing never hides them. Tapping the name still opens the list.
- **Under an item's name**, one small line. On Today and This week: when it was due or its time, then the first line of its note, cut off if long; with no note, "Once a week, any day" where that applies. In a checklist: its repeat. **Show details** in the three-dots menu shows everything an item has, with the whole note, in the same order on every screen, until it is turned off.
- **Ticking early:** on This week and in its checklist, the next time an item is due can be ticked before its day, if that is this week and once nothing earlier is open. The schedule stays as it is, and the item says when it was done. Not in routines, which are done on their day. A tick means "I've done it".
- **A checklist:** schedule and progress at the top, then sections. Each item shows its last 7 due times as dots: filled is done, hollow is not done, a dash is skipped or paused. TalkBack reads them as "done 5 of the last 7 times".
- **An item's history:** opens from its row of dots, or from Edit item. A month at a time, with "Done 14 of 20". Each day it was due has a mark in the shapes of the dots: filled is done, hollow is not done, a dash is skipped or paused, and a small dot is still open. Tapping one shows when it was done and changes it, which can be undone. Skipped ones don't count, and leave Today.
- **Skipping:** pressing and holding an item that is due offers "Skip this time", or "Don't skip" once it is skipped. On Today, This week and in its checklist.
- **Saving:** everything saves straight away. An edited item or checklist saves on going back, opening its history or leaving the app, as one change to undo; an empty name keeps the old one. There is no Save button. Something new has an Add button, and going back drops it.
- **Backups** (Settings): choosing a folder starts automatic backups, daily or weekly, and makes the first one straight away. Each is one JSON file named by its date, with everything in it. The last 14 are kept, and the app deletes only files it named itself, once the new one has been read back. If a backup fails, Today says so until one works. The folder belongs to the phone, so it is chosen again on a new one. A line under it says that the files are only on this phone unless they are copied elsewhere.
- **Restoring** says what is in the file and asks first, as it replaces everything. A copy of what was there is kept, so the last restore can be undone. A file that is cut short, or isn't a backup, changes nothing.
- **Send a backup** hands one file to the Share menu. **Export history for analysis** writes a CSV, one row for each time an item was due, which is the same in every language: English column names, ISO dates and times, and the outcomes `done`, `not_done`, `skipped`, `paused` and `open`. "value" is empty until items can have a score.
- **Edit item:** name, list, repeats, time, reminder, key item, keep until done, note.
- **Setting a time:** Material's dial, with its keyboard button to type instead. The app opens with whichever was used last.
- **Reminders:** every item starts with none. A reminder is at the item's time, some minutes before it, or at a time of its own on the day or up to days before. The notification has the item's name, "Due tomorrow" or its day if that is later, the start of its note, and **Done**, which ticks it, ahead of its day if need be. Items in a routine have no Done button before their day. Nothing comes for what is ticked, skipped or paused, and ticking in the app takes the notification away. Tapping it opens its checklist. One missed while the phone was off comes when it is on and unlocked, if the item is still open. The time of the next one, and nothing else, is kept where it can be read before the phone is unlocked, so that a restart doesn't make it late.
- **Choosing a reminder:** one row and one pop-up: none, at its time, 30 minutes or an hour before, on the day at 08:00, the day before at 19:00, or "Choose when", which asks for the day and time together, or how many minutes before.
- **Asking the phone:** the first reminder asks for notifications, then about the battery saver, then about exact times if they still aren't allowed. Without those, reminders come but can be late. If notifications are off, Today says so. Settings > Reminders shows all three.
- **Repeats:** the rule in plain words at the top with its next date ("Every month on the first Monday at 18:00"), then what that kind of repeat needs: weeks, days, dates, how many weeks or months apart, or a date. All kinds are in one list, with no separate Custom page. The 29th to 31st aren't offered, as a rule for them skips shorter months; "Last day of the month" is.
- **Add from text:** a count, lines that need fixing first, then everything else by list, each with a tick to leave it out. Tapping any line changes its text, and says how it is read while it is typed. An item the list has already shows what would change in it ("Every Tuesday → Every Wednesday"), or "No change" with its tick greyed out. A line can be told which item it replaces, for a new name. The button counts both ("Add 3, change 2"). Nothing is saved before it is tapped, and it is one change to undo. Nothing is ever removed. The format is in [text-format.md](en/reference/text-format.md).
- **Ways in:** "Add several" in a checklist's menu, "Paste a list" from the + button, several lines pasted into a new item, text shared from another app, or a text file opened with this one.
- **Share as text** (a checklist) and **Share lists as text** (Lists) write the same format to the Share menu.

### Procedures and rotations (to come)

- **A procedure** is a list of steps with no day of its own. An item opens it, or it is opened from Lists. On Today it is one row: the box ticks all of it, for a day it was done without the app, and the name opens the steps. Once started, the row says "3 of 8 steps".
- **The whole list is its main screen.** Steps can be ticked in any order, and have sections like any checklist. **Focus** shows one step at a time. There is no setting for which to use, as both are always there.
- **Each step** is done, skipped or not done, and keeps its own history. Pressing and holding offers "Skip this time" and "Not done".
- **Finishing:** once every step has an answer, it finishes by itself. **Finish** with some left blank names them and asks: "I did them" (done), "I didn't do them" (not done), "I couldn't do them" (skipped), or go back. It never guesses, as "couldn't" and "didn't" mean different things later.
- **What it counts as:** done if any step was done; otherwise not done if any step was not done; otherwise skipped. One left half done keeps its place until its time is up, and is then not done.
- **A finished procedure** opens as a record: when it was finished, and what was done, skipped or not done. A step can still be corrected. "Start again" is in the menu.
- **A rotation** is procedures that take turns, such as one room a month. The item shows whose turn it is. The turn moves on when it is done or skipped, and stays when it is missed. Its screen shows the order, when each last had its turn, "Skip this turn" and "Open steps". Procedures can be reordered, added and taken out.
- **Lists** has a group each for procedures and rotations, at the bottom.
- **Not done during the day:** pressing and holding any item that is due offers "Not done" beside "Skip this time", for something that won't happen today. It can be taken back.

### Focus (to come)

- One step fills the screen, with **Done** as the largest button, then **Skip** and **Not done**. It starts at the first step with no answer, and leaving it goes back to the list with everything kept.
- **Swiping** left or right looks at other steps and marks nothing. Small arrows do the same, for anyone who can't swipe.
- **Timer**, for a step with a length: a countdown to get ready, then it counts up while the step is held, once for each side or round. It waits for Done.
- **Sounds:** a spoken count with beeps, beeps only, or a buzz. The end has its own sound. With no voice on the phone, it beeps.
- **Settings**, once for the whole app: get-ready time (10 seconds), how often it speaks or beeps (10 seconds), the sound, and whether the next step's countdown starts by itself after Done (on).
- Looking at another step doesn't stop a timer. A label at the top shows it, and leads back to its step.

### Coming up, search and Review (to come)

- **Coming up** has a switch: Week, Month, Year. Month leaves out what is due every day or week, and Year what is due every month, so that rare things stand out. What is left out is one line that opens.
- **Search** looks in names and notes, in every list.
- **Review** shows how often things are done, over the last 4 weeks or 12 months: key items first, then each list. Tapping one shows its usual time beside its set time, its weekdays, and its steps if it has them.
- **A rate always shows what it rests on:** "82%, 23 of 28". Below 8 times due, it is the count alone, "2 of 4". Skipped and paused times don't count. No streaks, and no custom dates: an item's history and the CSV cover those.
- **Needs review** holds items not done or skipped 4 times in a row, or 2 times not done for a key item. For each: Keep, Change or Remove. Nothing pops up.

### First run, tips and Help (to come)

- **First run** is one screen, not a slideshow: "Show me how it works", four ready-made lists (morning, evening, weekly clean, weekly review), then New list, Paste a list and Restore a backup. A ready-made list is shown in full first, and items can be left out.
- **Get started** is a checklist of 9 steps at most, and each ticks itself when it is done. A step that leads to another screen has a back arrow to return, and one line saying what to do. It can be removed, and restarted from Settings.
- **Tips** are one line, shown once, one on a screen at most, and closed with a tap. "Show tips again" is in Settings.
- **Help** works offline and has a search. Groups: Start here, Get things in and out, Rules and schedules, Ideas, Questions. Each idea shows its list as text with an "Add this" button; one is a stretching routine, to show a procedure.

## Colour

The app colour is teal. Schemes come from Material 3's tonal spot generator with the seed `#00696E`.

| Role | Light | Dark |
|---|---|---|
| surface | `#f6fafa` | `#0a0f0f` |
| surfaceContainer | `#e7eff0` | `#131b1b` |
| onSurface | `#2a3435` | `#dce8e8` |
| onSurfaceVariant | `#566162` | `#a2adae` |
| outlineVariant | `#a9b4b4` | `#3f4a4a` |
| outline | `#727d7d` | `#6d7778` |
| primary | `#1a696d` | `#9bd0d3` |
| onPrimary | `#e5feff` | `#0c474b` |
| secondaryContainer | `#cce8e9` | `#273f41` |
| onSecondaryContainer | `#3d5658` | `#a9c4c6` |
| error (overdue) | `#a83836` | `#fa746f` |

Text has a contrast of at least 4.5:1, and tick boxes at least 3:1.

**Dark mode** follows the phone; a setting makes it always light or always dark. **Wallpaper colours** (Android 12 and later) are a setting, off by default.

**All colours are defined in one theme file.** Screens use role names, never colour values, so themes can be added later.

### List colours

Eight to choose from, as more would be hard to tell apart as small dots. Based on [Catppuccin](https://catppuccin.com/) (MIT licence): Latte in light mode, Mocha in dark. Four light ones are darkened to reach 3:1, and the dark green and teal are moved apart. They are used for dots, never for text.

| Name | Light | Dark |
|---|---|---|
| Red | `#d20f39` | `#f38ba8` |
| Peach | `#e65b08` | `#fab387` |
| Yellow | `#bd7818` | `#f9e2af` |
| Green | `#3e9b29` | `#8fd97f` |
| Teal | `#179299` | `#6fd3d6` |
| Blue | `#1e66f5` | `#89b4fa` |
| Mauve | `#8839ef` | `#cba6f7` |
| Pink | `#c662ac` | `#f5c2e7` |

## Type

The phone's own font (Roboto on most), in Material 3's type scale. All sizes are in sp, so they follow the phone's font size setting.

| Use | Style | Size |
|---|---|---|
| Screen title | Title Large | 22 |
| Item | Body Large | 16 |
| List name | Title Small, semi-bold | 14 |
| Second line, times, counts | Body Small | 12 |

## Icons

Material Symbols, Outlined, 24 dp, shipped with the app. Every icon button has a spoken label; bottom bar icons always show their name.

## Motion

- Ticking: the box fills and the tick draws, 150 ms.
- Finishing a checklist: the progress bar fills, then "All done" fades in, 300 ms. No confetti.
- Changing screen: Material 3's standard transitions.
- All motion is off when the phone's "Remove animations" setting is on.

## Haptics

A light tap on ticking (`CONFIRM`; `KEYBOARD_TAP` before Android 11), and none on unticking. It follows the phone's touch vibration setting.

## Undo and empty screens

- **Undo** and **Redo** buttons are always at the top of every screen with something to change, grey when there is nothing to undo. They cover every change to lists, items and ticks until the app is closed.
- Ticking shows no message. Only a deletion does, for 5 seconds, as what was deleted is no longer there to see.
- **Nothing due today:** "Nothing due today." with a button to This week.
- **No lists yet:** "Make your first checklist." with buttons for New checklist and Paste a list.
- **An empty checklist:** "Add the first item." with an Add button.
