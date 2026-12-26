# Text format

You can write checklists as plain text and add them to Byturns in one go. The app shows a preview first, and saves nothing until you tap the button.

```
# Morning every day 07:00
Drink water !key
## Get ready
Shower
Pack a bag every weekday
> Laptop and charger

# Chores
Bins out every tue !keep !remind-1d-19:00
Clean the fridge every 1st sat 10:00 #kitchen
Water the plants every 3 days
```

## Lines

| A line that starts with | Is |
|---|---|
| `# ` | A checklist. With a repeat it is a **routine**; without one it is a **recurring list**, whose items each have their own repeat |
| `# … !procedure` | A **procedure**: steps that wait until something opens them |
| `## ` | A section of that checklist |
| `>` | A note for the item above. Use more than one for a longer note |
| `//` | A comment, which is left out |
| Anything else | An item |

Empty lines are left out. So are bullets, numbers and boxes at the start of an item: `- `, `* `, `• `, `1. ` and `[ ] `.

If you already have a checklist or section with the same name, its items go into yours. An item that is already in that list is changed instead of added: see [Changing items](#changing-items).

## Items

An item is its name, then its repeat, then its marks: `Name every 1st mon 18:00 !key #tag`.

An item with no repeat follows its routine. In a recurring list it is a one-off: due on the day you add it, and kept until it is done.

### Repeats

| Write | Means |
|---|---|
| `every day` or `daily` | Every day |
| `every weekday` or `weekdays` | Monday to Friday |
| `every mon` or `every mon, thu` | On those days |
| `every 3 days` | Every 3 days |
| `every 2 weeks mon` | Every second Monday |
| `every week` or `weekly` | Once a week, any day |
| `every month` or `monthly` | Once a month, any day |
| `every 1st mon` | The first Monday of each month |
| `every 2nd, 4th sat, sun` | The second and fourth Saturday and Sunday |
| `every last fri` | The last Friday of each month |
| `every 1st, 15th` | The 1st and 15th of each month |
| `every last day` | The last day of each month |
| `every 3 months 22nd` | The 22nd, every third month |
| `every 12 mar` | Every year on 12 March |
| `once 2026-12-28` | Once, on that date |

- Days are `mon` or `monday`. Months are `mar` or `march`. The words are in English whatever language the app is in.
- Weeks of the month are `1st` to `4th` and `last`. Dates are `1st` to `28th` and `last day`, as not every month has a 29th, 30th or 31st.
- `every other day` is the same as `every 2 days`.
- "And", "on", "the" and commas can go between the words: `every month on the 1st and 3rd mon`.
- "Any day" repeats don't work in a routine, which is done on its day.

### Time and first day

- **Time:** `18:00`, `6pm` or `6:30pm`, at the end or just before the repeat.
- **First day:** `from 2027-01-04` or `from 4 jan 2027`, after the repeat. Without it, the repeat counts from the day you add it.

### Marks

| Write | Means |
|---|---|
| `!key` | A key item, which stands out |
| `!keep` | Keep until done: it stays as overdue until you tick it |
| `!remind` | Remind at the item's time |
| `!remind-30m` or `!remind-1h` | Remind 30 minutes or 1 hour before its time, up to a day |
| `!remind-08:00` | Remind on the day at 08:00 |
| `!remind-1d-19:00` | Remind the day before at 19:00, up to 30 days before |
| `#tag` | A tag. The app keeps it, but doesn't show tags yet |

### Opening a procedure

`!opens` and a name, last on the line, makes an item open a procedure or a rotation:

```
# Morning every day 07:00
Stretch !key !opens Stretching

# Stretching !procedure
Calves
> Knee bent, 1 minute each side
Hips
```

- The procedure can be in the same text, before or after the item, or in the app already. A rotation has to be in the app: it can't be written as text.
- A step can have a note, tags, `!key` and a section. It has no repeat, time or reminder, as those belong to the item that opens it.
- A procedure can have the same name as another checklist. `# Stretching !procedure` never changes a routine called Stretching.

### Names that look like repeats

Put the name in quotes to use it exactly as it is: `"Check every door" every day`.

## Changing items

To change items you already have, write their list and their names, with only what is different:

```
# Morning
Pack a bag 08:15
> Laptop, charger and lunch
```

- **Only what is written changes.** Without a repeat, time, note or mark, the item keeps the one it has. A repeat without a time keeps the item's time.
- **A note replaces the old one.** A `>` with nothing after it removes the note.
- **An item under a `## ` section** moves to that section.
- **Nothing is removed.** Items the text leaves out stay as they are. To take off a mark, a time or a reminder, change the item in the app.
- **The list itself stays as it is.** A repeat after its name is only used for a new list.
- **Names are matched** whatever their capitals. For a new name, tap the line in the preview and choose which item it **Replaces**. The item keeps its history.

The preview shows each change before it is saved, and one undo takes them all back.

## Lines that aren't understood

The app never guesses. A line it can't read in full is shown first in the preview, with the part it didn't understand, for you to change or to use as a name:

```
Social every firts mon     Didn't understand “firts”
```

## Sharing

**Share as text** in a checklist's menu, and **Share lists as text** on the Lists tab, write this format. Anyone with Byturns can add it.

The text holds checklists, sections, items, notes, repeats and marks. It doesn't hold colours or history. For those, use a backup.
