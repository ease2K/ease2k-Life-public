# ease2k-Life Changelog

**English** | [简体中文](CHANGELOG.zh-CN.md)

Recorded in reverse chronological order by code change date. Actual availability depends on site deployment.

## 2027-01-02

- **Fixed** · Customer · Fixed post detail list rendering, non-hash shop switching on mobile ordering, and cold-load race conditions on direct order detail links; added manual refresh and merchant rejection/cancellation reasons to order details.
- **Fixed** · Merchant · Switched rider order acceptance, pickup, and delivery confirmations to in-app dialogs, and fixed double select arrows and narrow-screen crowding across apps.
- **Refactored** · Developer · Standardized all five web apps on React 19 and Vite 8, extracted shared region and image utilities, and added shared package type checking; removed legacy cloud storage, Hutool, and redundant password implementations on the backend and split checkout and fulfillment services.
- **Improved** · Developer · Switched containers to layered Oracle JDK 21 images, consolidated the database migration manifest, and expanded bilingual local startup docs, architecture responsibility labels, public CI, and API docs.

## 2027-01-01

- **Fixed** · Customer · Fixed storage access crashes in private browsing mode, polling and switching race conditions on mobile ordering and shop lists, and stale review/ordering sessions remaining active after password changes or account bans.
- **Improved** · Customer · Switched address deletion and order cancellation in mobile ordering to accessible in-app confirmation dialogs, and applied themes before startup across all five apps to eliminate dark-mode flash on load.
- **Improved** · Platform · Switched admin charts to incremental updates with lazy-loaded routes, and added database query indexes, account version caching, and cross-database deduplication to reduce analytics and high-concurrency query overhead.
- **Fixed** · Developer · Added login rate limiting, review image content validation, and consistent stock lock ordering during order cancellation; hardened dual-proxy IP forwarding, container memory limits, and WebSocket keepalive; upgraded JJWT and Jackson 3 and optimized parallel scoped GitHub Actions builds.

## 2026-12-31

- **Fixed** · Customer · Prevented stale queries from overwriting follow and like states while preserving in-flight pagination, serialized writes for the same follow relationship, and fixed missing GEO index entries and stale coordinates after shop location updates.
- **Improved** · Developer · Changed follow-feed delivery to persist asynchronously from a follower snapshot taken at moderation time with retry support for failed batches, adding a delivery task table and startup migration checks.

## 2026-12-30

- **Improved** · Customer · Linked "Merchant Onboarding" directly to merchant registration while keeping the legacy store management entry available.
- **Added** · Merchant · Merchants approved for delivery can sign in directly to store operations with their existing merchant account, and store riders can accept, pick up, and complete deliveries in the standalone rider app.
- **Improved** · Platform · Separated shop listing approval from delivery approval, and centralized store manager management, store performance, refund appeals, and audit logs in the platform console.
- **Added** · Merchant · Merchants can enter the merchant console from the review site, set their own credentials, submit shop applications, track review progress, revise rejected details, and apply for delivery separately after approval.
- **Added** · Platform · New shop reviews now show the merchant account and contact phone; duplicate shop name checks span pending and published listings as well as renames.

## 2026-12-29

- **Added** · Customer · Account settings now support uploading and cropping avatars and editing nicknames, with page width aligned to the profile page.
- **Added** · Customer · Added a check-in calendar in the profile page to view monthly check-in dates and totals.
- **Improved** · Customer · Unified category names and order across Discover and Shop pages, making Family and Fitness directly selectable.
- **Improved** · Customer · Automatically compress images before upload, capping avatars at 50 KB and post images at 300 KB each.

- **Improved** · Customer · Unified ease2k Life branding across the website, sign-in pages, and verification emails; password setup and reset now support visibility toggles and require confirmation.
- **Improved** · Platform · Unified ease2k Life branding across the admin sign-in page, navigation, and browser titles.

## 2026-12-28

- **Added** · Platform · Operations analytics now support choosing an independent comparison date range, displaying both periods, deltas, and change rates in metric cards and CSV exports.
- **Added** · Customer · Order details now display a timeline with timestamps and notes for refund requests, merchant reviews, appeals, and platform decisions.
- **Added** · Merchant · Dashboard and menu views now highlight sold-out and low-stock items, let managers adjust alert thresholds, and support quick restocking by 5, 10, 20, or custom quantities.
- **Improved** · Customer · Reorder now previews price changes and unavailable, invalid-spec, or out-of-stock reasons, appending available items to the existing cart upon confirmation.
- **Added** · Customer · Customers can pause or resume shop browsing history for the current browser while keeping existing history and favorites intact.
- **Added** · Customer · Favorite shops can be organized into account-level folders with create, rename, delete, cross-device viewing, filtering, and moving; deleting a folder keeps its saved shops.
- **Fixed** · Merchant · Audit logs now accurately display grants and revocations of in-store voucher redemption permissions instead of showing unrecognized permissions as none.
- **Added** · Customer · Review search now supports deleting individual keywords as well as pausing and resuming local recent search history.
- **Added** · Platform · In-store voucher orders can now be filtered by status or looked up directly by order number.
- **Improved** · Platform · Returning to user management from report handling or reported comments preserves current search filters and pagination while refreshing report counts.
- **Added** · Customer · Starting a review post from a shop detail page preselects that shop, and prompts whether to switch shops if an unfinished draft exists.
- **Improved** · Platform · Bulk shop reassignment now previews target shop counts and totals, requiring re-confirmation if the target changes.
- **Fixed** · Customer · Editing comments now persists after changing sort order or collapsing replies, and in-flight replies no longer submit duplicates.
- **Added** · Platform · Operations reports can now export current-period and prior-period metrics, deltas, and change rates, with monetary amounts recorded in cents.
- **Improved** · Merchant · Failed in-store voucher redemption requests automatically verify order status with read-only refresh, and closing the dialog clears the previous code.
- **Added** · Merchant · Dishes and combos support per-portion restocking with a projected stock preview before submission and conflict verification on concurrent stock changes.
- **Fixed** · Customer · Returning from a shop detail page or refreshing the profile page now preserves the browsing history tab when it was open.
- **Improved** · Merchant · The dispatch dialog supports refreshing riders and tasks, requires re-confirmation when delivery progress changes, and disables reassignment after pickup.
- **Improved** · Merchant · Returning to notifications, reviews, or refund audits after inspecting an order preserves pagination, page size, and notification read states.

## 2026-12-27

- **Refactored** · Customer · Migrated mobile ordering to React DOM and Vite while preserving existing links, sign-in sessions, and checkout notes on return.
- **Fixed** · Customer · Fixed an issue where loading reviews or entering refund/appeal reasons on historical order details could freeze and block navigation back.
- **Improved** · Platform · Invalid custom report dates now show inline errors while keeping the current report intact, and switching presets lets you reuse the last applied dates.
- **Fixed** · Customer · In-store vouchers and delivery coupons now report load failures separately, and the profile page shows an empty state when no delivery coupons are available.
- **Fixed** · Customer · Full-viewport backgrounds now cover delivery order and related pages, and search input text is vertically centered.
- **Improved** · Customer · Refined layouts for shop details, profile, ordering menu, and shopping cart.
- **Improved** · Platform · Unified shop filters and sign-in panels, and improved narrow-screen navigation and report displays.
- **Improved** · Developer · Local startup now checks review database migrations for vouchers, likes, and follows, reporting missing columns and indexes.

- **Fixed** · Platform · Verified image digests after upload, added automatic retries when new tags are briefly unavailable, and queued prefetching for consecutive releases.
- **Improved** · Platform · Reused query results when multiple instances request the same report concurrently, with independent concurrency limits for transacting user counts.
- **Fixed** · Platform · Operations reports now reload on corrupted cache entries, and requests waiting on the same report can be interrupted independently.
- **Improved** · Customer · Batched follow-feed delivery so publishing to large follower counts no longer loads all recipients into memory at once.
- **Fixed** · Merchant · When updating dish or combo stock after a concurrent change, managers can review the latest stock in the dialog and retry without re-entering the quantity.

## 2026-12-26

- **Improved** · Platform · Combined current-period and prior-period queries in operations analytics and reduced memory allocation when counting cross-database transacting users.
- **Improved** · Platform · Added database indexes for operations analytics and onboarding review statistics.
- **Improved** · Customer · Added database indexes for post comment queries.
- **Added** · Platform · Operations overview, user and merchant growth, delivery and in-store voucher transactions, and content moderation analytics now support period comparisons, rankings, and CSV export.
- **Added** · Customer · Standard in-store vouchers and flash-sale orders now support simulated payment, cancellation, refunds, dynamic redemption codes, status filtering, and validity display.
- **Added** · Merchant · Store managers can authorize staff to preview and redeem their store's in-store vouchers and view orders and redemption logs.
- **Added** · Platform · Publishing in-store vouchers now supports setting validity periods and querying transaction logs, refunds, redemptions, and stock compensation records.

## 2026-12-24

- **Improved** · Customer · Changed login verification codes to a six-box input supporting digit-by-digit entry and paste; added drag-and-drop and button reordering for post images, carousel browsing for shop and post photos, smooth like-count transitions, and unified action toasts.
- **Added** · Platform · The platform console can publish standard in-store vouchers and flash-sale campaigns, toggle standard voucher availability, and view orders and redemption logs.
- **Added** · Platform · Added review user lookup, report inspection, content hiding, account ban/unban, and moderation logs.
- **Added** · Customer · Signed-in users can report other users' review posts, comments, and replies.
- **Added** · Platform · Added searching, hiding, and restoring review posts or comments, handling reported comments, and viewing moderation records.
- **Added** · Platform · Added editing review shop profiles, managing categories and ordering, and bulk reassigning shops by city or district.
- **Added** · Customer · City selection now supports searching newly added cities that have shops, while geolocation continues to fall back to local city centers.
- **Added** · Platform · The platform console now supports independent platform sign-in, shop filtering, enabling/suspending/restoring delivery services, reviewing onboarding applications, and changing passwords.
- **Refactored** · Developer · Renamed merchant and ordering app directories to `merchant-web` and `takeout-app` while keeping build commands intact; unified backend Java package names by module and moved the monolith entry point to `com.ease2k.life.server.LifeApplication`.

## 2026-12-23

- **Added** · Merchant · Store managers can configure riders, view auto-dispatch assignments, and manually reassign orders; riders can accept, pick up, and confirm delivery from their workspace.
- **Added** · Customer · Delivery order details now show delivery progress and the assigned rider's name.
- **Added** · Customer · Search now supports combining shop name, district, address, city, and category keywords, filtering by category and average budget, and sorting by relevance, rating, sales, or price.
- **Added** · Customer · The home page now recommends shops based on signed-in users' favorites and recent views with explanation tags, with options to switch back to overall rating or distance.

- **Added** · Merchant · Signed-in review users can apply for delivery from existing shops, track progress and review comments under "Me", and resubmit if rejected.
- **Added** · Platform · "Onboarding Review" now supports filtering applications, rejecting requests, or enabling delivery after verification; approval creates a store manager account with a one-time initial password.

- **Added** · Developer · Added local reconciliation for order payments, refunds, stock reservations, coupons, and message delivery logs, with per-store requeuing of individual failed messages by original message ID.

- **Fixed** · Customer · Standalone delivery deployments now also support checkout price previews showing confirmation totals with original delivery and packaging fees.

- **Added** · Customer · Completed simulated-payment orders now support full or partial refund requests, review notes, and platform appeals if rejected by the merchant.
- **Added** · Merchant · Store managers can review store refunds, with revenue deducting approved refunds by order date.
- **Added** · Platform · Platform staff can review customer appeals and merchant handling records, resolve refunds, and inspect audit logs.

- **Added** · Customer · Signed-in users can favorite shops and view favorites alongside up to 100 recently viewed shops under "Me", with single-item removal and clear-history actions; added nearby shops by straight-line distance and radius on the home page.

- **Added** · Merchant · Store managers can create, edit, and publish limited delivery threshold coupons with budgets and validity windows, pause/resume/stop issuance, and monitor claim progress, redemption rates, and discount cost.
- **Added** · Customer · Campaign names are now displayed on shop pages, personal coupon wallets, and checkout; already-claimed coupons remain usable within their validity window after issuance is paused or stopped.

- **Added** · Customer · Paid and completed orders can now be rated and reviewed with merchant replies visible in order details, and shop pages display verified delivery ratings and anonymous reviews separately.
- **Added** · Merchant · Order reviews page now supports paginated browsing, linked order details, and public replies with per-store and staff permission controls.

- **Added** · Merchant · Store managers can configure minimum order amount, delivery fee, per-item packaging fee, business hours, and delivery districts in Store Settings, with changes recorded in audit logs.
- **Added** · Customer · Checkout automatically recalculates totals when changing address, scheduled time, or coupon, and re-verifies pricing on submission; historical orders preserve the fee rules from when they were placed.

## 2026-12-22

- **Added** · Developer · Added an isolated local environment for monitoring service health, rehearsing failure alerts, and benchmarking concurrency across menus, caches, cart updates, flash sales, and order placement.
- **Fixed** · Customer · Concurrent first-time cart additions now automatically retry on database lock conflicts to reduce add-to-cart failures.
- **Added** · Developer · Added commit-based frontend and backend image publishing after private mainline verification, with single-host write-paused backups, version checks, rollback, and temporary container drills.

- **Fixed** · Customer · Guest users can now view merchant-uploaded product images directly without signing in to the review site first.
- **Added** · Developer · Container verification now covers coupon claiming, ordering, rejection coupon return, fulfillment, and cross-store reconciliation, plus dual-database recovery on an isolated MySQL instance.
- **Added** · Developer · Operations mode now generates request IDs for synchronous requests to correlate responses with processing logs.
- **Added** · Platform · Operations dashboard now supports viewing store revenue rankings, shares, and order completion for today, the past 7 days, and the past 30 days.
- **Added** · Merchant · Analytics now includes a store overview showing revenue, average order value, and completion rate for the selected date.

## 2026-12-21

- **Improved** · Customer · Coalesced store status and sold-out checks during concurrent menu browsing; large carts now verify stock in batches by item type, aggregating quantities across flavors of the same item to report shortages faster while preserving the cart.
- **Improved** · Developer · Coalesced lock requests per shop within an instance on shop detail cache misses to reduce Redis lock contention; added isolated cache concurrency tests and dual-store HTTP load tests for menus, flash sales, limited-stock orders, and duplicate submissions to pinpoint slow requests, pool queuing, and stock row-lock waits.
- **Improved** · Developer · The monolith can enable RabbitMQ and Kafka on demand; order notifications, timeout compensation, status history, and real-time stats are isolated per store, with temporary middleware integration checks.
- **Improved** · Customer · Added one-click filter reset when shop search or order filters return no results, bottom-of-list retry when loading more orders fails, and progress feedback during coupon claiming, payment, and cancellation.
- **Improved** · Merchant · Order actions now display the order number and result on success, and empty filtered lists offer a shortcut to view all orders.
- **Fixed** · Customer · Scheduled delivery now requires a future delivery time and lets users pick a new slot without losing their cart or coupon if the time passes; fixed intermittent checkout errors on rapid duplicate submissions of the same cart.
- **Refactored** · Developer · Moved backend modules under `backend/` and split database scripts into review, takeout, and platform directories under `database/` without requiring existing databases to be rebuilt.

## 2026-12-20

- **Refactored** · Developer · Moved review, mobile ordering, and admin apps into `frontend/apps/` with unified dependency installation and shared order status codes, coupon contracts, currency formatting, and theme tokens.
- **Refactored** · Developer · Extracted `life-marketing` to centralize in-store vouchers, flash sales, and delivery threshold coupons while preserving existing claim, redemption, and return rules.
- **Refactored** · Developer · Moved shop query and category services into the merchant center, routed follow and post user lookups through the user center, and co-located takeout persistence models with their mappers and services.
- **Refactored** · Developer · Extracted `life-merchant` to centralize shop directories, service toggles, accounts, audit logs, and order notification scopes while keeping existing APIs and database schemas intact.
- **Refactored** · Developer · Extracted `life-user` to centralize platform sign-in, user profiles, takeout customer mapping, and ordering sessions while keeping existing APIs and database schemas intact.
- **Refactored** · Customer · Standardized ordering on mobile web (H5) with Life sign-in and guest checkout, removing WeChat Mini Program and web pairing entries.
- **Refactored** · Developer · Shared a Maven parent POM and `life-common` across review, takeout, and monolith modules for base exceptions, pagination, cache TTLs, and thread context; standalone review builds use `mvn -pl review/backend -am verify`.
- **Added** · Customer · Claim free delivery threshold coupons on review shop pages and apply them at checkout to discount item totals; coupons return automatically on cancellation, rejection, or unpaid timeout and can be tracked in the profile page.
- **Added** · Customer · Order directly from shop pages without signing in again after logging into the review site, and filter delivery orders by store under "My Delivery Orders".
- **Fixed** · Customer · Switching stores now refreshes the menu and orders for the selected store, and invalid store links show guidance to return.
- **Added** · Merchant · Each store independently manages its menu and stock; sold-out items stop accepting orders, and cancellations automatically restore deducted stock.
- **Added** · Merchant · Store managers can apply cashier, kitchen, or read-only role templates and fine-tune individual permissions for pricing, order acceptance, and refunds.
- **Added** · Platform · Enable or pause delivery in shop management and inspect account, pricing, and refund audit logs; disabling delivery is blocked while unfinished orders remain.
- **Improved** · Platform · Newly created and reset accounts must change their password on first sign-in; disabling an account or forcing sign-out immediately invalidates existing sessions.
- **Added** · Developer · Public release provides standalone source code, sample database scripts, and automated checks; the website and repository share this changelog.

## 2026-12-19

- **Added** · Developer · Combined review and takeout into a single workspace so local development can be started with one command.
