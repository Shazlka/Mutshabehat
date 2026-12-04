# Device smoke checklist

1. Open Cloud Account, sign in, and return to the reader; expect the reader to rebuild for the signed-in account and show only that account's reading and memorization data.
2. Open Cloud Account and sign out; expect the reader to rebuild for the signed-out account and not retain the previous account's private progress.
3. Open Backup, export a backup, choose a destination in the file picker, and confirm the backup file appears there.
4. Change a bookmark or memorization status, restore the exported backup through the file picker, and expect the restored state to replace the later change.
5. In the reader, tap a page bookmark star; expect the star to fill and the page to appear first in Bookmarks.
6. Relaunch the app and open Bookmarks; expect the bookmark to remain and the list to stay newest-first.
7. Tap the same page bookmark star again; expect the star to clear and the page to disappear from Bookmarks.
8. Open Memorization History after updates on several days; expect newest batches first, with each row's ayah count and status transition matching the performed update.
9. Open Memorization Goals after making progress; expect the percentage and remaining ayat/pages to match the dashboard totals.
10. Signed in, turn a page (or change a memorization status) and background the app within 2 seconds; on a second device or after relaunch, expect the change already synced, and no duplicate upload afterwards (ReaderView flushes pending sync when the scene leaves `.active`).
11. In Reading Statistics, swipe a row a little (well under the action distance); expect it to spring back with no action. Swipe past about 75 pt; expect the row action. Drag far in either direction; expect the row to stop moving at about 130 pt.
12. Run once per release of this refactor, and always after a device install (back up first).
