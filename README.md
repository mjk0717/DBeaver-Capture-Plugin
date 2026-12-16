# SQL-Screenshot

Export a SQL query and its first 10 result rows as a single PNG from the DBeaver SQL editor. Select multiple queries to save **one PNG per query**. The image expands to include long SQL statements and columns beyond the visible area of the grid.

**[Download the v1.2.2 installer ZIP](https://github.com/mjk0717/DBeaver-Capture-Plugin/releases/download/v1.2.2/SQL-Screenshot-1.2.2.zip)** · [Release notes and checksum](https://github.com/mjk0717/DBeaver-Capture-Plugin/releases/tag/v1.2.2) · [Full-size 28-column example](samples/wide.png)

![SQL query and the first 10 of 25 result rows in one PNG](samples/ten-rows.png)

See [a query with its longest line on line 103](samples/long-sql.png) and [the first 10 of 200 rows](samples/first-ten-of-200.png).

## Installation

**Upgrading from an earlier version?** If the installed feature is named **SQL-Screenshot**, use the ZIP below to update it. If you still have the older **SQL Screenshot Export for DBeaver** feature, uninstall it under **Help → About DBeaver → Installation Details → Installed Software** and restart first to avoid duplicate commands.

1. Download **SQL-Screenshot-1.2.2.zip** above and leave it zipped. GitHub's **Source code (zip)** contains the project source.
2. In DBeaver, go to **Help → Install New Software… → Add… → Archive…** and select the ZIP.
3. Expand **SQL Editor Extensions** and select **SQL-Screenshot**. You can leave **Group items by category** checked.
4. Review the installation details, complete the installation, and restart DBeaver normally. DBeaver may ask you to trust the unsigned package.

## Export from the SQL editor

In a connected SQL editor, select the statements you want to export, right-click, and choose **Execute → Export as Screenshot...**. The command appears just below **Export from Query**. With no selection, the plugin searches the entire script for eligible queries.

![Execute submenu with Export as Screenshot directly below Export from Query](samples/context-menu.png)

Use **Next** to advance and **Back** to revise your choices. **Export** becomes available only on the final page.

Version 1.2.2 adds DBeaver's step list on the left. An arrow marks the current step and check marks identify completed steps. Click a step to revisit it without losing your settings. The sidebar and buttons both require a query selection and an output folder before confirmation.

![DBeaver export wizard showing Queries as completed and Settings as the current step](samples/wizard-settings.png)

| Wizard page | What to do |
| --- | --- |
| [Queries](samples/wizard-queries.png) | Select at least one SELECT statement. All listed queries are selected by default. |
| [Settings](samples/wizard-settings.png) | Choose a theme and set the maximum column width. The defaults are the editor theme and 500 px per column. |
| [Output](samples/wizard-output.png) | Choose a destination folder and whether to open it after export. |
| [Confirm](samples/wizard-confirm.png) | Review the connection, query count, theme, column width, and destination, then click **Export**. |

> **Export reruns the selected queries in order on the active connection.** Functions called by a SELECT can modify data. Use trusted queries and a read-only account. The plugin saves SQL text, results, and error messages without redaction.

## Dark mode

On the **Settings** page, select **Dark mode** to save dark PNGs while using a light editor theme. Clear the checkbox to follow the editor theme. The plugin remembers your choice and leaves DBeaver's theme unchanged.

| Use the editor theme | Export in dark mode |
| --- | --- |
| [![First 10 of 200 rows in a light theme](samples/light.png)](samples/light.png) | [![The same query exported in dark mode](samples/dark.png)](samples/dark.png) |

Both examples were captured in DBeaver Community 26.2.5 with the English UI. The plugin converts light areas when saving the PNG, so colors may differ from [DBeaver's native dark theme](samples/native-dark.png).

## Example — Export two queries as two PNGs

Run this example in H2 without creating any tables.

```sql
-- Orders
SELECT X AS ID, X * 1200 AS AMOUNT FROM SYSTEM_RANGE(1, 25);

-- Total
SELECT SUM(X * 1200) AS TOTAL FROM SYSTEM_RANGE(1, 25);
```

- **[001_Orders.png](samples/ten-rows.png)** shows the first 10 of 25 orders. The `200` in the footer is DBeaver's fetch size.
- **002_Total.png** shows the sum of all 25 orders, 390,000. The 10-row limit applies only to the displayed grid.

![Second PNG showing the total for all 25 orders in one row](samples/total.png)

The plugin names each file using its sequence number and the first SQL comment. Without a comment, it uses the table name for a single-table query or falls back to `Query`. It appends `_2`, `_3`, and so on to preserve existing files.

### Query errors

If the database returns an error, the plugin saves an image with `_ERROR` before the file extension and tries the next query. Subsequent queries may also fail if the database aborts the transaction.

![Error image for a query that references a missing table](samples/error.png)

## Tested versions

The upgrade from SQL-Screenshot v1.2.1 to v1.2.2 was tested with p2 on DBeaver Community 26.2.5 for Windows x64. The installed plugin matched the packaged JAR by SHA-256. The H2 2.3.232 integration tests passed on the same DBeaver version.

The table summarizes tests of the earlier v1.1.0 build before the plugin ID changed. These versions have not been retested with the renamed package.

| DBeaver version | Community | Enterprise |
| --- | --- | --- |
| 25.0.0 | Installation and export, including the native dark theme | Compilation and installation |
| 25.1.0 | Installation and export | Compilation and installation |
| 25.2.0 | Installation and export | Compilation and installation |
| 25.3.0 | Installation and export, including the light theme | Compilation and installation |
| 26.3.0 | Installation and export | Compilation and installation |

Community tests used H2 2.3.232 and covered the SQL editor context menu, export wizard, and dark PNGs. Enterprise testing ran without an activated license, so the menu and screenshot export remain unverified. Other operating systems have yet to be tested.

## Behavior and limitations

- The plugin uses SQL editor styling and DBeaver's result grid. It omits the right-hand Panels bar and recreates tabs, filter state, line numbers, and execution time for the image. Folded code may lose syntax highlighting.
- The plugin may skip statements it cannot parse, statements that modify data, and SQL with variables or bind parameters. A comment or string containing a data modification keyword can also cause a valid query to be skipped.
- Long cell values may be clipped to the column width. Images are at least 620 px wide. Export fails if either dimension exceeds 32,000 logical pixels or the total area exceeds 32 million logical pixels. High display scaling can increase memory use.
- The database may read the full result set even when the image shows only 10 rows. Cancellation may have to wait for the current driver call to return.
- Restarting with `-clean` caused the plugin to disappear in a copy of a test installation. If this happens, reinstall the ZIP and restart normally.

## Build from source

The build was tested with Windows PowerShell, JDK 25, and DBeaver Community 26.2.5 with its bundled JRE. The default DBeaver path is `%LOCALAPPDATA%\DBeaver`. Use `-DBeaver` to specify another path.

```powershell
.\package.ps1
```

`package.ps1` runs `build.ps1` and uses DBeaver's p2 publishers to package the plugin and assign it to the category defined in `category.xml`. The local build produces `dist\SQL-Screenshot-1.2.2.zip` and `dist\SQL-Screenshot_1.2.2.jar`.

### Integration tests

Download the [H2 2.3.232 JAR](https://repo.maven.apache.org/maven2/com/h2database/h2/2.3.232/h2-2.3.232.jar) and use a DBeaver distribution without the plugin installed.

```powershell
.\tests\smoke.ps1 -H2Jar C:\tools\h2-2.3.232.jar
```

The test script creates a separate DBeaver installation and workspace under `build` and runs against an in-memory H2 database. It checks the location of the export command, sidebar and button navigation, input validation, dark backgrounds in the editor and grid, the 10-row limit, SQL errors, empty results, WITH clauses, 28-column results, 103-line queries, and exclusion of data modification statements. Logs, PNGs, and the test installation remain under `build` after the run.
