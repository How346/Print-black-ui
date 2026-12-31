# Noko Print Studio 2.2.0

Native Android app that prints straight to an **HP LaserJet M1005** over USB OTG.

## What's new in 2.0

**Connection fix (no more connected / not connected flicker)**
One state machine (`PrinterConnection`) owns the link. It never polls, ignores duplicate
USB events, only leaves "Connected" on a real unplug or failed transfer, and only updates
the screen when something actually changed. It also reconnects on plug-in and after one
failed transfer, and keeps the link when you switch apps.

**Landscape fix**
The printer needs a portrait raster. Landscape pages are now rotated into one before
sending (the old version sent a sideways raster).

**Screens**
Home (printer status, Documents / Photos / Type or paste / Test page, Recent files) and a
Preview screen with sheet navigation, B&W / grayscale preview, copies, and Print.

**Settings (bottom sheet)**
Paper A4, Letter, Legal, A5, B5, Executive · Orientation auto / portrait / landscape ·
Pages all / odd / even / custom range ("1-3, 5, 8-") · reverse order · manual double-sided
(odd pages, flip prompt, even pages) · pages per sheet 1/2/4/6/9 · scaling fit / fill / actual ·
margins · position · sheet numbers · borders · text mode vs photo halftone · darkness ·
brightness · contrast · toner saver · copies with collate · text size · photo rotation.

**Files**
PDF, JPG/PNG/WebP/BMP/GIF (multi-select, EXIF-aware), TXT/CSV/LOG/MD, DOCX (text only).
Open or share files from other apps straight into Noko Print. Dark mode. Landscape phones.

## Limits
- Monochrome printer: colour is converted to grey.
- No automatic duplex or scanning over this USB raster path.
- DOCX prints text only (no images/formatting); export to PDF for exact layout.
- Not an Android system print service, so other apps use Share / Open with.

## Build
Push to GitHub: the workflow builds `app-debug.apk` (artifact `noko-print`).
Or locally: `cd android && gradle assembleDebug` (JDK 17, Android SDK 34, NDK 26.1, CMake 3.22).

## 2.1.0 fixes
- Settings sheet scrolls smoothly and can no longer close by accident (close with Done, X or back).
- Print reliability: auto reconnect and resend if the USB handle went stale, stuck-permission fix,
  job can never leave the app stuck, wake lock + screen kept on while printing, more memory for big photos.
- Failed prints show a clear dialog with Try again.
- Polish: swipe between sheets, fades, paper-edge preview, live "Print N sheets" button, Reset settings.

## 2.2.0
- **Darkness really works**: levels 1-5 are applied in the app (and still sent to the printer), the
  preview shows the change, and toner saver is applied the same way.
- **Auto darkness (default)**: analyses each page and matches the original - sharp text for documents,
  tone-mapped halftone for photos and mixed pages.
- **Test pages**: numbered shade ramp 0-10 with percentages and your current darkness, plus a
  5-page "Darkness levels" print so you can pick the best level for your printer.
- **Word (.docx)**: real layout - fonts, bold/italic/underline, sizes, alignment, spacing, lists,
  tables with borders and shading, pictures, page breaks, page size and margins.
- **Excel (.xlsx) and CSV**: column widths, row heights, number/date/percent/currency formats,
  bold/alignment/wrap, borders, fills, merged cells; fitted to page width and split across pages.
- Old binary .doc/.xls files are not supported - save as .docx/.xlsx or export to PDF.

## 2.3.0 (Studio UI/UX & Reliability Polish)
- **Hardware Print Studio Redesign**: Warm archival paper (light) and matte graphite (dark) palette, refined monochrome iconography, asymmetric action hierarchy, and clean tonal card structure.
- **Interactive Preview Stage**: Pinch-to-zoom and double-tap zoom (1x to 3.5x) with drag panning, Reset Zoom pill, sheet jump dialog, and contextual top-bar actions (quick 90° Rotate for photos, Edit Note for plain text).
- **1-Tap Quick Settings Strip**: Instant Paper, Orientation, Darkness, and Pages-per-sheet chips right above the print dock.
- **Bug Fixes**: Fixed orphaned "Reverse back sides" label when Manual Duplex was OFF, dismissed lingering "Preparing document…" snackbar on load, added edge-to-edge system bar inset handling, cancelled overlapping preview fade animations, added Clear All recents, and upgraded Quick Note dialog with in-place Paste.
