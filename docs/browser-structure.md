# Browser and file operations

Paths below are relative to [the application package](../app/src/main/java/th/gigabeat/wpscloudbridge/).

## Where to make changes

| Change | Files in `ui/browser/` |
| --- | --- |
| Screen state, prompts and events | `BrowserUiState.kt` |
| Listing, navigation, account switching and coordinating user actions | `CloudBrowserViewModel.kt` |
| Search across providers and Google Drive parent paths | `BrowserSearch.kt` |
| Type filters, sorting and folder grouping | `BrowserFiltering.kt` |
| Map files and tracked shortcuts to rows | `BrowserEntries.kt` |
| Selection state and keyboard or pointer ranges | `BrowserSelection.kt` and `BrowserSelectionLogic.kt` |
| List and grid layout, individual cards, context menus | `BrowserFiles.kt`, `BrowserFileCards.kt`, `BrowserFileMenu.kt` |
| Preview and properties jobs | `BrowserFileDetails.kt` |
| Preview, properties and history UI | `QuickPreviewDialog.kt`, `PropertiesDialog.kt`, `VersionHistoryDialog.kt` |
| Transfer controls, duplicate prompts and completion messages | `TransferDialogs.kt`, `TransferSummary.kt` |
| Account, input, conflict and shortcut dialogs | `BrowserDialogs.kt` |

## Behavior to preserve

- Search results include the owning account. Use `CloudItem.selectionKey` for selection because different accounts can return the same file ID. Preserve successful accounts' results when one provider fails. Propagate cancellation so an abandoned query cannot replace a newer result.
- Selection reads the current filtered order when a range starts or changes. A full reset clears the anchor. Clearing only the selected IDs keeps the anchor for subsequent keyboard navigation.
- `BrowserFileDetails` launches work in the ViewModel scope. Dismissing a dialog cancels its job. Keep unrelated prompts intact when updating a single field in `ModalStates`.
- `sync/SyncCoordinator.kt` exposes preview preparation. `sync/PreviewLoader.kt` chooses the preview source and prepares local data. Both use `sync/TrackedFileMetadata.kt` for path and revision checks.
- `sync/TransferTree.kt` scans source trees and indexes destination children. `sync/CloudTransferManager.kt` owns execution and progress.

## Verification

Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` with the local release signing configuration. The browser tests include `BrowserOperationsTest` for account failures, cancellation and selection, and `BrowserEntriesTest` for row mapping and ordering.
