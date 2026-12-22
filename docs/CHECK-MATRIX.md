# Memoria check matrix

What "done" means here: three consecutive full passes with zero failures.

A pass is one build walked screen by screen, with a frame looked at for every row. A single defect at any point resets the pass count to zero, and the fix lands before the next pass starts.

Rules that keep the count honest:

- A row passes only when a frame from the current build shows it working. Code existing is not a pass.

- Every row is walked once per pass, in every style. The theme and the performance profile rotate per pass, so the matrix is covered without tripling the rows:

  - Pass 1: light, balanced profile
  - Pass 2: dark, balanced profile
  - Pass 3: AMOLED black, low performance profile (the 4 GB floor)
- A row that fails is recorded with the defect named, not a note to look at it later.

## Pass state

| Pass | Build | Result | Failures |
| --- | --- | --- | --- |
| 1 | 78b04fe | FAIL | app-icon thumbnails render black; grid tiles bleed off both edges; three styles barely differ in light mode |
| 2 | abb8ffd | FAIL | app-icon thumbnails still black; Appearance page stays light in a dark app; Glass title black on black |
| 3 | d2ed19a | FAIL | Glass half fixed: readable title, but back arrow, search and status bar still dark on the near-black page |
| 4 | 5c54c57 | FAIL | Glass in light: readable title but back arrow, search and status bar still dark; expanded settings card white under white text |
| 5 | 70739e1 | FAIL | Glass Appearance and Performance pages render light content on a dark page: light cards, dark labels, invisible title |
| 6 | 4a880c3 | clean on the rows inspected | none in the 9 rows inspected; the rest of the matrix was not looked at in this pass |

The three columns in the row table are the three most recent passes. A dash means the row has not
been inspected yet, which is not a pass.

Two entries in the pass 1 record were corrected after looking at the frames at full resolution
instead of at contact-sheet scale: the editor tool row was never doubled (that was a scaling
artifact), and the styles were never indistinguishable (the Appearance page ignored the theme, so
every style was captured on the same light page). A contact sheet finds candidates; only a
full-resolution frame decides.

Consecutive clean passes: **0**

## Release gates before any 1.0.0 handoff

- [ ] **Nothing written outside app-private storage.** Confirm the new build
      writes only inside its own private directories. Worth knowing on its own,
      and it is the one gate that survived: the owner has already removed the
      earlier build from his phone, so 1.0.0 is a clean first install with
      nothing to carry over, and no side-by-side check or migration notice is
      needed.

## Known gaps recorded, not yet rows

- `LAYOUT-DIALOG-GLYPH`: the layout dialog's section header still draws the stock
  Material grid glyph. The collection control in the app bar uses Memoria's own
  four-tile mark. Changing the dialog needs its `IconData` parameter turned into a
  widget, so it waits for the next pass through that file, with a render to check.

## Rows

| # | Screen | What is walked | Style | P1 | P2 | P3 | Defect |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | GRID-1 | Collection grid, day sections | Editorial | - | - | pass | |
| 2 | GRID-1 | Collection grid, day sections | Glass | - | - | - | |
| 3 | GRID-1 | Collection grid, day sections | Compact | - | - | - | |
| 4 | GRID-2 | Grid with an empty day / no media | Editorial | - | - | - | |
| 5 | GRID-2 | Grid with an empty day / no media | Glass | - | - | - | |
| 6 | GRID-2 | Grid with an empty day / no media | Compact | - | - | - | |
| 7 | GRID-3 | Thumbnails while loading | Editorial | - | - | - | |
| 8 | GRID-3 | Thumbnails while loading | Glass | - | - | - | |
| 9 | GRID-3 | Thumbnails while loading | Compact | - | - | - | |
| 10 | GRID-4 | Sort and group changed | Editorial | - | - | - | |
| 11 | GRID-4 | Sort and group changed | Glass | - | - | - | |
| 12 | GRID-4 | Sort and group changed | Compact | - | - | - | |
| 13 | GRID-5 | Selection mode with a selected set | Editorial | - | - | - | |
| 14 | GRID-5 | Selection mode with a selected set | Glass | - | - | - | |
| 15 | GRID-5 | Selection mode with a selected set | Compact | - | - | - | |
| 16 | ALB-1 | Albums list | Editorial | - | - | - | |
| 17 | ALB-1 | Albums list | Glass | - | - | - | |
| 18 | ALB-1 | Albums list | Compact | - | - | - | |
| 19 | ALB-2 | Album contents | Editorial | - | - | - | |
| 20 | ALB-2 | Album contents | Glass | - | - | - | |
| 21 | ALB-2 | Album contents | Compact | - | - | - | |
| 22 | ALB-3 | Folder explorer | Editorial | - | - | - | |
| 23 | ALB-3 | Folder explorer | Glass | - | - | - | |
| 24 | ALB-3 | Folder explorer | Compact | - | - | - | |
| 25 | HID-1 | Hidden folder locked and unlocked | Editorial | - | - | - | |
| 26 | HID-1 | Hidden folder locked and unlocked | Glass | - | - | - | |
| 27 | HID-1 | Hidden folder locked and unlocked | Compact | - | - | - | |
| 28 | SRCH-1 | Search, empty query | Editorial | - | - | - | |
| 29 | SRCH-1 | Search, empty query | Glass | - | - | - | |
| 30 | SRCH-1 | Search, empty query | Compact | - | - | - | |
| 31 | SRCH-2 | Search with results | Editorial | - | - | - | |
| 32 | SRCH-2 | Search with results | Glass | - | - | - | |
| 33 | SRCH-2 | Search with results | Compact | - | - | - | |
| 34 | SRCH-3 | Search with no results | Editorial | - | - | - | |
| 35 | SRCH-3 | Search with no results | Glass | - | - | - | |
| 36 | SRCH-3 | Search with no results | Compact | - | - | - | |
| 37 | VIEW-1 | Photo viewer | Editorial | - | - | - | |
| 38 | VIEW-1 | Photo viewer | Glass | - | - | - | |
| 39 | VIEW-1 | Photo viewer | Compact | - | - | - | |
| 40 | VIEW-2 | Photo viewer zoomed | Editorial | - | - | - | |
| 41 | VIEW-2 | Photo viewer zoomed | Glass | - | - | - | |
| 42 | VIEW-2 | Photo viewer zoomed | Compact | - | - | - | |
| 43 | VID-1 | Video player playing | Editorial | - | - | - | |
| 44 | VID-1 | Video player playing | Glass | - | - | - | |
| 45 | VID-1 | Video player playing | Compact | - | - | - | |
| 46 | VID-2 | Video player controls shown | Editorial | - | - | - | |
| 47 | VID-2 | Video player controls shown | Glass | - | - | - | |
| 48 | VID-2 | Video player controls shown | Compact | - | - | - | |
| 49 | ED-1 | Editor shell, tool row | Editorial | - | - | pass | |
| 50 | ED-1 | Editor shell, tool row | Glass | - | - | - | |
| 51 | ED-1 | Editor shell, tool row | Compact | - | - | - | |
| 52 | ED-2 | Crop panel | Editorial | - | - | - | |
| 53 | ED-2 | Crop panel | Glass | - | - | - | |
| 54 | ED-2 | Crop panel | Compact | - | - | - | |
| 55 | ED-3 | Rotate and mirror panel | Editorial | - | - | - | |
| 56 | ED-3 | Rotate and mirror panel | Glass | - | - | - | |
| 57 | ED-3 | Rotate and mirror panel | Compact | - | - | - | |
| 58 | ED-4 | Filters panel with a filter applied | Editorial | - | - | - | |
| 59 | ED-4 | Filters panel with a filter applied | Glass | - | - | - | |
| 60 | ED-4 | Filters panel with a filter applied | Compact | - | - | - | |
| 61 | ED-5 | Draw panel with a stroke | Editorial | - | - | - | |
| 62 | ED-5 | Draw panel with a stroke | Glass | - | - | - | |
| 63 | ED-5 | Draw panel with a stroke | Compact | - | - | - | |
| 64 | ED-6 | Blur panel | Editorial | - | - | - | |
| 65 | ED-6 | Blur panel | Glass | - | - | - | |
| 66 | ED-6 | Blur panel | Compact | - | - | - | |
| 67 | ED-7 | Text panel with text placed | Editorial | - | - | - | |
| 68 | ED-7 | Text panel with text placed | Glass | - | - | - | |
| 69 | ED-7 | Text panel with text placed | Compact | - | - | - | |
| 70 | ED-8 | Compress panel | Editorial | - | - | - | |
| 71 | ED-8 | Compress panel | Glass | - | - | - | |
| 72 | ED-8 | Compress panel | Compact | - | - | - | |
| 73 | ED-9 | Upscale panel | Editorial | - | - | - | |
| 74 | ED-9 | Upscale panel | Glass | - | - | - | |
| 75 | ED-9 | Upscale panel | Compact | - | - | - | |
| 76 | ED-10 | Save and save-as | Editorial | - | - | - | |
| 77 | ED-10 | Save and save-as | Glass | - | - | - | |
| 78 | ED-10 | Save and save-as | Compact | - | - | - | |
| 79 | ED-11 | Undo and redo state | Editorial | - | - | - | |
| 80 | ED-11 | Undo and redo state | Glass | - | - | - | |
| 81 | ED-11 | Undo and redo state | Compact | - | - | - | |
| 82 | SET-1 | Settings list | Editorial | - | - | pass | |
| 83 | SET-1 | Settings list | Glass | - | - | pass | |
| 84 | SET-1 | Settings list | Compact | - | - | pass | |
| 85 | SET-2 | Appearance page | Editorial | - | - | pass | |
| 86 | SET-2 | Appearance page | Glass | - | - | pass | |
| 87 | SET-2 | Appearance page | Compact | - | - | - | |
| 88 | SET-3 | Performance page | Editorial | - | - | pass | |
| 89 | SET-3 | Performance page | Glass | - | - | pass | |
| 90 | SET-3 | Performance page | Compact | - | - | - | |
| 91 | SET-4 | Navigation inner page | Editorial | - | - | - | |
| 92 | SET-4 | Navigation inner page | Glass | - | - | - | |
| 93 | SET-4 | Navigation inner page | Compact | - | - | - | |
| 94 | SET-5 | Thumbnails inner page | Editorial | - | - | - | |
| 95 | SET-5 | Thumbnails inner page | Glass | - | - | - | |
| 96 | SET-5 | Thumbnails inner page | Compact | - | - | - | |
| 97 | SET-6 | Viewer inner page | Editorial | - | - | - | |
| 98 | SET-6 | Viewer inner page | Glass | - | - | - | |
| 99 | SET-6 | Viewer inner page | Compact | - | - | - | |
| 100 | SET-7 | Video inner page | Editorial | - | - | - | |
| 101 | SET-7 | Video inner page | Glass | - | - | - | |
| 102 | SET-7 | Video inner page | Compact | - | - | - | |
| 103 | SET-8 | Privacy inner page | Editorial | - | - | - | |
| 104 | SET-8 | Privacy inner page | Glass | - | - | - | |
| 105 | SET-8 | Privacy inner page | Compact | - | - | - | |
| 106 | SET-9 | Accessibility inner page | Editorial | - | - | - | |
| 107 | SET-9 | Accessibility inner page | Glass | - | - | - | |
| 108 | SET-9 | Accessibility inner page | Compact | - | - | - | |
| 109 | SET-10 | Display inner page | Editorial | - | - | - | |
| 110 | SET-10 | Display inner page | Glass | - | - | - | |
| 111 | SET-10 | Display inner page | Compact | - | - | - | |
| 112 | SET-11 | Language inner page | Editorial | - | - | - | |
| 113 | SET-11 | Language inner page | Glass | - | - | - | |
| 114 | SET-11 | Language inner page | Compact | - | - | - | |
| 115 | SET-12 | Cloud backup inner page | Editorial | - | - | - | |
| 116 | SET-12 | Cloud backup inner page | Glass | - | - | - | |
| 117 | SET-12 | Cloud backup inner page | Compact | - | - | - | |
| 118 | BK-1 | Cloud backup upload running | Editorial | - | - | - | |
| 119 | BK-1 | Cloud backup upload running | Glass | - | - | - | |
| 120 | BK-1 | Cloud backup upload running | Compact | - | - | - | |
| 121 | BK-2 | Cloud backup upload finished | Editorial | - | - | - | |
| 122 | BK-2 | Cloud backup upload finished | Glass | - | - | - | |
| 123 | BK-2 | Cloud backup upload finished | Compact | - | - | - | |
| 124 | BK-3 | Cloud backup restore | Editorial | - | - | - | |
| 125 | BK-3 | Cloud backup restore | Glass | - | - | - | |
| 126 | BK-3 | Cloud backup restore | Compact | - | - | - | |
| 127 | PERM-1 | First run, terms and permissions | Editorial | - | - | - | |
| 128 | PERM-1 | First run, terms and permissions | Glass | - | - | - | |
| 129 | PERM-1 | First run, terms and permissions | Compact | - | - | - | |
| 130 | PERM-2 | Permission denied state | Editorial | - | - | - | |
| 131 | PERM-2 | Permission denied state | Glass | - | - | - | |
| 132 | PERM-2 | Permission denied state | Compact | - | - | - | |
| 133 | MISC-1 | Bin, empty and with items | Editorial | - | - | - | |
| 134 | MISC-1 | Bin, empty and with items | Glass | - | - | - | |
| 135 | MISC-1 | Bin, empty and with items | Compact | - | - | - | |
| 136 | MISC-2 | Dialogs: confirm delete | Editorial | - | - | - | |
| 137 | MISC-2 | Dialogs: confirm delete | Glass | - | - | - | |
| 138 | MISC-2 | Dialogs: confirm delete | Compact | - | - | - | |
| 139 | MISC-3 | Bottom sheets | Editorial | - | - | - | |
| 140 | MISC-3 | Bottom sheets | Glass | - | - | - | |
| 141 | MISC-3 | Bottom sheets | Compact | - | - | - | |
| 142 | MISC-4 | Empty state, no media at all | Editorial | - | - | - | |
| 143 | MISC-4 | Empty state, no media at all | Glass | - | - | - | |
| 144 | MISC-4 | Empty state, no media at all | Compact | - | - | - | |
| 145 | MISC-5 | Error state, unreadable media | Editorial | - | - | - | |
| 146 | MISC-5 | Error state, unreadable media | Glass | - | - | - | |
| 147 | MISC-5 | Error state, unreadable media | Compact | - | - | - | |
| 148 | UPD-1 | Updater, update available | Editorial | - | - | - | |
| 149 | UPD-1 | Updater, update available | Glass | - | - | - | |
| 150 | UPD-1 | Updater, update available | Compact | - | - | - | |
| 151 | UPD-2 | About page | Editorial | - | - | - | |
| 152 | UPD-2 | About page | Glass | - | - | - | |
| 153 | UPD-2 | About page | Compact | - | - | - | |

Total rows: 153 (51 screens x 3 styles).

## Pass 1 findings (build 78b04fe, light theme, balanced profile)

Looked at: 01-grid, 02-drawer, 07-albums, 09-search, 10-search-typed, 11-selection, 13-photo-viewer,
14-editor, 18-editor-crop, 20-editor-blur, 24-editor-text, 26-editor-compress, 27-editor-upscale,
31-settings-top, 33-settings-navigation-page, 36-appearance-page, 37-performance-page,
40-style1/2/3-appearance.

PASSED on sight:
- SET-1 Settings list, Editorial: cards, per-section tinted chips, one-line subtitles.
- SET-3 Performance page: pill group with Balanced on, three switches, the cost line under it.
- SET-4 Navigation inner page, Compact: dense rows, hairline group, small monochrome icons.
- GRID-1 Collection grid loads real photos and a video tile with its duration badge.

FAILED, with the defect named:
- ED-1 WITHDRAWN. The editor tool row was reported as doubled labels. At full resolution the
  row is correct: one icon, one label, the selection chip on the right tool. The doubling was a
  contact-sheet scaling artifact and the defect never existed.
- SET-2 Appearance page: the four app-icon thumbnails render as plain black rounded squares.
  Root cause found in pass 2: `assets/` in pubspec does not recurse, so `assets/logo/` was never
  in the apk and the tiles were empty. Fixed in d2ed19a, proven in the pass 3 frames.
- STYLES WITHDRAWN as stated. Editorial and Compact are visibly different designs at full size.
  What was actually wrong is that the Appearance page ignored the theme, so all three styles were
  captured on the same light page and looked alike; and Glass kept a light scheme over its
  near-black page. Both are fixed in d2ed19a and 5c54c57.
- GRID-1 layout: the first tile touches the left screen edge and the last column is clipped on
  the right, so the grid has no horizontal padding.

Not covered by this run: sort change, hidden folders, backup upload and restore, permission
states, empty and error states, the updater, save/save-as, undo/redo, dialogs and sheets.
