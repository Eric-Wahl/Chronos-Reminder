/**
 * Hook to parse and structure changelog data
 */

export interface ChangelogEntry {
  section: string;
  subsection?: string;
  items: string[];
}

export interface ChangelogVersion {
  version: string;
  date: string;
  categories: {
    name: string;
    entries: ChangelogEntry[];
  }[];
}

export const useChangelogParser = () => {
  const parseChangelog = (): ChangelogVersion[] => {
    const changelogText = `# Changelog

All notable changes to this project will be documented in this file.

## [1.4.1] - 10/12/2026

### Fixes

- The logout button in the website's top bar now says "Logout" next to its icon: the icon alone could be mistaken for a login button.

## [1.4.0] - 29/11/2026

### Major additions

- **Routines**: a new web & Android module to help small habits take hold — brushing your teeth every night, vacuuming on Mondays and Thursdays, something on the 15th of each month. Gentle hints, no pressure. There is no Discord bot command for it.
  - Daily, weekly (chosen weekdays) or monthly routines, each with one or several schedules (e.g. charge your watch on Sunday at 20:00 and on Wednesday at 21:00).
  - Answer with Done, Skip or Later, and correct the last 7 days. A routine day ends at 4 AM, so a late-night answer still counts for the evening before.
  - Missed weekly and monthly routines can be caught up for a limited time.
  - Exceptional skip for emergencies or travel: it validates a routine without doing it, requires a reason, and is limited to 4 days per 30 days.
  - Pause one routine, or everything at once for your holidays, with an optional date to resume automatically.
  - A routines calendar with day, week and month views.
- **Routine notifications** (Android app): answer straight from the notification, with "All done" when several routines share the same time. "Later" offers 15 minutes, 3 hours or tonight. Answering on one device or on the web clears the notification on the others. Routines can also be used without any notification.
- **Daily recap**: an optional end-of-day notification, at 21:30 by default, to check off what is left.
- **Progress, streaks and badges**: daily and weekly progress rings, a streak of weeks reaching 80% of your routines, and badges for 1, 4, 12, 26 and 52 weeks in a row. It can all be turned off.

### Minor additions

- Android app: Routines joins the bottom bar, and your account moves to an icon at the top of the screen.
- Android app: home screen shortcuts to Routines and the Day Planner.
- Android app: routines can be consulted and answered offline; answers are sent once the connection is back.

### Fixes

- Fixed Day Planner items being deleted when two accounts were merged (for example when linking Discord).
- Fixed merging accounts failing entirely when the account with an email address was merged into one without it.

## [1.3.2] - 26/10/2026

### Minor additions

- **Display timezone switch**: when your device is in a different timezone than your Chronos account, the Timezone card on the Reminders page now offers a switch to show times in your device's timezone instead. The choice applies across the whole website (reminders, calendar, reminder details, Don't Forget Me, account and API key dates) and is remembered on this device. It only affects how times are displayed — reminders are still scheduled and delivered in your account's timezone, and the date/time fields you fill in are still read in it. The first time we notice that your device and account timezones differ, a one-time popup explains the shift and lets you pick.

### Fixes

- Fixed the Reminders page calendar, list, and day details showing times (and sometimes the wrong day) in the device's timezone instead of the account's, which could make a reminder appear on a different day than it actually fires.
- Fixed the reminder details page showing the previous day for the reminder date on devices west of UTC.

## [1.3.1] - 15/09/2026

### Major additions

- **Automatic cleanup of abandoned reminders**: a reminder or "Don't Forget Me" delivery channel that's been failing, unresolved, for 14 days straight is now cleaned up automatically — the broken reminder is removed, or for DFM only the failing channel (Discord DM or email) is turned off, never your note's content.

### Minor additions

- Mobile Day Planner: bottom navigation label shortened from "Don't Forget Me" to "DFM" so it fits alongside the other tabs.
- Mobile Day Planner: new Consult view — a compact, read-only-style layout for reviewing your day (still lets you reorder and check items) alongside the existing Edit view.
- Mobile Day Planner: moving a task between Morning and Afternoon is now available from the Consult view too, not just Edit.
- Mobile Day Planner: added a light vibration when checking off a task, and reworded the "Clear" button so it's clearer it erases your whole plan.
- Mobile Day Planner: fixed the on-screen keyboard covering the Afternoon input field when adding a task.

### Fixes

- Fixed a mislabeled error ("failed to send DM") showing up for Discord *channel* reminder failures, making them read like a DM problem.
- Reminder delivery failure logs for known, unrecoverable Discord errors (closed DMs, no mutual server, missing permissions) no longer include a full stack trace — only genuinely unexpected errors do now, so real bugs stay easy to spot.

## [1.3.0] - 18/08/2026

### Major additions

- **Day Planner**: a new web & mobile page for planning your day, separate from Reminders and Don't Forget Me — it sends no notifications of its own, it's just a list you consult and clear when you're done.
  - Two columns, Morning and Afternoon, to organize your day's tasks.
  - Drag and drop to reorder tasks, or to move them between columns.
  - Optionally link a task to an existing Don't Forget Me item — checking one checks the other.
  - Clear your whole plan in one click once your day is done.
- **Reminder delivery failures are no longer silent**: if the bot can't deliver a reminder (e.g. it's missing a permission in a Discord channel), you now get a DM explaining exactly what went wrong, and the failure is recorded in a new general error log for troubleshooting.

### Minor additions

- Clearer error messages when the bot is missing Discord permissions — \`/remindus\` now explains when it can't see the selected channel and how to fix it (granting "View Channel" is enough; Administrator is not required).

### Fixes

- Fixed reminder and "Don't Forget Me" delivery failures (e.g. missing Discord permissions) sometimes not being recorded anywhere, making them impossible to diagnose after the fact.
- Fixed the bot incorrectly logging users out of the web/mobile app whenever an unrelated Discord-side permission check failed.
- Fixed some Discord bot views showing reminder times in UTC instead of the account's configured timezone.

## [1.2.7] - 04/07/2026

### Major additions

- **Mobile app**: Chronos is now available as a native Android app, with feature parity for reminders, Don't Forget Me, and account management.
- **Discord preferences**: customize how reminders are delivered on Discord, from the web app, the mobile app, or the new \`/preferences\` bot command.
  - Toggle whether reminders include a generated image, in addition to the text.
  - Toggle whether reminders show a Snooze button.

### Minor additions

- Per-account limits of 100 reminders and 100 "Don't Forget Me" items to prevent abuse.
- Account preferences reorganized into a single "Preferences" section, with a "Discord" subcategory shown only when a Discord identity is linked.

## [1.1.0] - 12/06/2026

### Major additions

- **Don't Forget Me (DFM)** feature: A private note-taking tool with recurring reminders
  - Create and manage a personal note with multiple todo items
  - Check/uncheck items as you complete them
  - Set up recurring reminders for your note (daily, weekly, monthly, yearly, workdays, weekends)
  - Choose reminder destinations (Discord DM and/or Email)
  - Send your note on-demand to all configured destinations
  - Web dashboard for managing your note and reminders
  - Discord bot commands for quick access: \`/dfm create\`, \`/dfm list\`, \`/dfm delete\`, \`/dfm set-reminder\`, \`/dfm send\`

### Minor additions

- **Email delivery for reminders**: Users can now receive reminders via email in addition to Discord and Webhooks.
  - Configure email delivery on a per-reminder basis
  - Requires linking a Chronos web account with an email address
  - Works seamlessly alongside Discord DM and Channel destinations
- API cooldown mechanism for DFM send operations to prevent abuse
- Complete Swagger documentation for all DFM endpoints

## [1.0.3] - 02/06/2026

### Minor additions

- New Terms & Privacy Policy page at \`/terms\` with full EN/FR/ES translations.
- New Bot command \`/terms\` displaying a summary of the privacy policy with a link to the full page.
- Footer now includes a "Terms & Privacy" link on all pages.

### Fixes

- Fixed account deletion confirmation being broken for French and Spanish users (typed word was hardcoded to "DELETE" regardless of language).

## [1.0.2] - 29/12/2025

### Fixes

- Fixed the datetime parser to correctly parse dates for january when specific conditions are met.

## [1.0.1] - 16/11/2025

### Fixes

- Fixed an issue where users could not change their timezone after it was initially set.

## [1.0.0] - 9/11/2025

Final release of Chronos Reminder with the following features:

### Major additions

- Complete home page with 3D models, descriptions and app details.
- Header UI improvements
- Footer UI improvements
- Reminders dashboard with pagination, search and filters
- Changelog page
- Contact page with form submission
- Account settings page
- API Key management
- Rate limiting for API calls
- Status page with uptime kuma integration
- Documentation site with guides and API references with GitBook
- Reset password flow
- Email verification flow
- Official Discord server for support and community
- Reminders getting paused then later resumed don't try to resend missed reminders, instead just continue from the next occurrence.
- Complete containerization and deployment scripts for production use.
- New Bot commands:
- - \`/hourglass\` launch a quick timer
- - \`/support\` get the link to the official support server
- - \`/help\` complete help command listing all available commands and their usage.
- - \`/timezone display\` show the user's current timezone

### Minor additions

- Improved responsiveness for mobile devices.
- Performance optimizations on main engine
- User can now delete their account from settings.
- Minor translation fixes and improvements.

### Fixes

- Reminders editing now properly updates the reminder without putting back the old values.
- Fixed various UI bugs and layout issues.
- Fixed timezone handling issues in the reminders creation flow.

## [Alpha 0.2.0] - 20-10-2025

### Major additions

##### Web App

First release of the web application with the following features:

- User authentication
- - Login with email and password
- - OAuth2 login with Discord
- API authentication using JWT tokens and cookie sessions
- Dark/Light mode toggle
- French, English and Spanish language support
- First version of the Header and Footer components
- Main reminders dashboard
- Discord DM Reminders creation
- CRUD operations for reminders

### Minor additions

#### Discord Bot

- Now display pretty /profile embeds with onfly drawn graphs.
- Added \`/timezone display\` command to view current timezone.

## [Alpha 0.1.0] - 01-10-2025

### Major additions

#### Discord Bot

First release of the Discord bot with the following features:

- Added \`/timezone set/list\` commands to manage user timezones.
- Added \`/remindme\` command to set direct message reminders.
- Added \`/remindus\` command to set channel reminders.
- Implemented \`/profile\` command to view user profile and integrations.
- Introduced \`/reminders\` command with subcommands for managing reminders (delete, list, show, pause, restart).
- Added \`/calculatetime\` command for time calculations.
- Enabled snooze functionality for direct message reminders.

#### Engine

- Implemented the main scheduler for handling reminders.
- Implemented garbage collection for old reminders.
- Implemented CHANNEL_DISCORD dispatcher with role mention support.
- Implemented DM_DISCORD dispatcher.
- Implemented recurrence handling for reminders.
- Added recalculation of next occurrence on restart to avoid spam.
- Added a full timezone handling system.
- Implemented testing for the recalculation of next occurrences and the datetime input parser.
- Added Swagger documentation for the REST API.
- Database table storing reminder errors to log failed reminder deliveries.

#### System

- Cache Sytem: Added caching for user account data to reduce database load.
- Whole server is dockerized for easier deployment and development.
- Server is now built with a CI/CD pipeline using GitHub Actions.`;

    const versions: ChangelogVersion[] = [];
    const versionRegex = /## \[([^\]]+)\]\s*-\s*(.+)/g;

    let match;
    const versionMatches = [];

    while ((match = versionRegex.exec(changelogText)) !== null) {
      versionMatches.push({
        version: match[1],
        date: match[2],
        index: match.index,
      });
    }

    // Process each version
    for (let i = 0; i < versionMatches.length; i++) {
      const currentVersion = versionMatches[i];
      const nextVersionIndex =
        i + 1 < versionMatches.length
          ? versionMatches[i + 1].index
          : changelogText.length;

      const versionContent = changelogText.substring(
        currentVersion.index,
        nextVersionIndex,
      );

      const categories = [];
      const categoryMatches = Array.from(
        versionContent.matchAll(/### (.+?)\n([\s\S]*?)(?=###|$)/g),
      );

      for (const categoryMatch of categoryMatches) {
        const categoryName = categoryMatch[1];
        const categoryBody = categoryMatch[2];

        const entries: ChangelogEntry[] = [];
        const sectionMatches = Array.from(
          categoryBody.matchAll(/#### (.+?)\n([\s\S]*?)(?=####|$)/g),
        );

        for (const sectionMatch of sectionMatches) {
          const sectionName = sectionMatch[1];
          const sectionBody = sectionMatch[2];

          const lines = sectionBody
            .split("\n")
            .filter((line) => line.trim().startsWith("-"));
          const items = lines.map((line) => {
            // Remove leading dashes and trim, handling nested items
            const item = line.replace(/^\s*-\s*/, "").trim();
            return item;
          });

          if (items.length > 0) {
            entries.push({
              section: sectionName,
              items: items,
            });
          }
        }

        // If no sections found, treat body as direct items
        if (entries.length === 0) {
          const lines = categoryBody
            .split("\n")
            .filter((line) => line.trim().startsWith("-"));
          const items = lines.map((line) =>
            line.replace(/^\s*-\s*/, "").trim(),
          );

          if (items.length > 0) {
            entries.push({
              section: "",
              items: items,
            });
          }
        }

        if (entries.length > 0) {
          categories.push({
            name: categoryName,
            entries: entries,
          });
        }
      }

      versions.push({
        version: currentVersion.version,
        date: currentVersion.date,
        categories: categories,
      });
    }

    return versions;
  };

  return { parseChangelog };
};
