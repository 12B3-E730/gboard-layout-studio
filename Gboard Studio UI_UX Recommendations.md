# Gboard Studio — UI/UX Improvement Specification

This document outlines **what** user interface and user experience changes should be made to improve clarity, reduce cognitive load, establish visual hierarchy, and streamline workflows across the application.

---

## 1. Global & Navigation

*   **Dynamic Setup Banner:** Hide or collapse the *"Select this Gboard APK as your active keyboard"* warning banner once the app detects that it is already enabled and set as the active input method.
*   **Consistent Top App Bar Actions:** Standardize the right-side action area in the top bar across all screens so primary actions (like `Test` and `Save`) remain predictable and do not cause layout shifts when switching between the dashboard and editor.
*   **Touch Target Sizing:** Increase the interactive hit-areas for small icon buttons (such as the pin icon, overflow menu `⋮`, undo/redo arrows, and key-navigation arrows) to meet standard mobile accessibility minimums.

---

## 2. Dashboard / Home Screen (`Layouts` Tab)

*   **Card Action Hierarchy:** Reduce button clutter on layout cards by establishing a clear primary action (`Edit`) and demoting secondary actions (`Use Now`, `Add to Bar` / `In Switcher`) into either subtle toggles or the card's overflow menu (`⋮`).
*   **Consistent Button Layout:** Ensure card footers maintain a uniform button count and layout regardless of whether a layout is currently `ACTIVE` or inactive (avoid disappearing buttons that shift horizontal alignment).
*   **Redundant Status Indicators:** Consolidate the status badges (`ACTIVE`, `IN BAR`) and the footer status buttons (`Use Now`, `In Switcher`) so the card does not display the same state twice in two different visual styles.
*   **Search & Filter Visibility:** Automatically hide the search bar and filter chips (`All`, `In Bar`, `Pinned`) when the total number of saved layouts is small (e.g., fewer than 5), freeing up vertical screen real estate for the layout previews.
*   **Keyboard Preview Legibility:** Increase the contrast and font size of key legends inside the mini-keyboard card previews so complex scripts (e.g., Bangla) are readable without opening the editor.

---

## 3. Quick Bar & Rules Tab

*   **Visual Preview of the Quick-Switch Bar:** Add a live, non-interactive visual preview at the top of the `Quick Bar & Rules` tab showing how the bar will actually appear above the keyboard based on the selected visibility mode (`Always Show`, `Pinned Only`, `Hidden`).
*   **Reorderable Switcher Chips:** Make the chips inside the *"Active in Switcher Bar"* section visibly draggable (with drag handles) so users understand they can reorder how layouts appear in the switcher.
*   **Rule Card Consistency:** Align the visual padding, corner radii, and header hierarchy between the *"In-Keyboard Quick-Switch Bar"* card and the *"App & Input Auto-Switch Rules"* card.

---

## 4. Layout Editor — Visual & Information Hierarchy

*   **De-clutter Key Preview Canvas:**
    *   Move secondary key metadata (such as `+17` popup counts and `R1:C2` grid coordinates) out of the default canvas view or behind a toggleable **"Inspector / Debug Overlay"** mode so the keyboard canvas accurately reflects how the keyboard will look in real use.
    *   Highlight the currently selected key with a clearer, high-contrast focus ring and subtle elevation rather than a thin border alone.
*   **Collapsible / Expandable Property Inspector:** Allow the bottom key-configuration sheet to expand upward into a larger drawer (or allow the top keyboard preview to collapse into a mini-strip) so users do not have to scroll through cramped, tiny viewports to edit key states and popups.
*   **Plain-Language Labels (Hide Raw Schema Keys):**
    *   Remove raw internal JSON/code identifiers from primary form labels (e.g., display `Shift Character` instead of `Shift Char (shift_char)`, `Reset Context on Space` instead of `Reset Context on Space (reset_on_space)`).
    *   Reserve raw schema keys exclusively for the `JSON` tab or an optional "Developer Labels" setting.
*   **Contextual Empty States:** Replace empty text boxes for unassigned states (e.g., `Alt Char` when no Alt layer is active) with a clear prompt or collapsed accordion so users aren't presented with irrelevant fields.

---

## 5. Layout Editor — Key & Sub-Tab Navigation

*   **Scrollable / Overflow-Safe Layer Tabs:** Make the layer bar (`BASE`, `SHIFT`, `CAPS`, `ALT`, `+ Page`) horizontally scrollable with clear edge fade indicators so adding multiple custom pages does not compress or truncate existing tab labels.
*   **Simplified Key-Inspector Sub-Tabs:** Group the key property tabs (`General`, `States`, `Popups & Swipes (7)`, `Dynamic`) more cleanly and replace raw numeric counters like `(7)` with cleaner visual indicators (such as a small dot badge) when non-default values are configured.
*   **Sticky Key Header Bar:** Keep the selected key's navigation bar (`R3:C9 • ণ`, `<`, `>`, `Move`, `Copy`, `Delete`) pinned at the top of the bottom sheet while scrolling through its properties so users can step between adjacent keys without losing their scroll position.
*   **Actionable Toolbar Grouping:** Separate destructive or batch-level actions (`Batch`, `Swap`) from additive actions (`+ Key`, `+ Row`) in the canvas toolbar using a visual divider or overflow menu to prevent accidental taps.

---

## 6. Dynamic Rules & JSON Views

*   **Human-Readable Rule Cards:** Format items under *"Combined / Priority Rules"* (e.g., `#1 after=('a' [1 key]) → á / Á`) into structured visual pills (Trigger → Output) rather than raw code-like strings, and expose drag handles for priority reordering.
*   **JSON Tab Readability & Utility:**
    *   Add line numbers and a one-tap `Copy JSON` button in the `JSON` tab header.
    *   Replace the pill-style segmented control (`Clean Schema`, `Studio Meta`, `Moshi Format`) with a cleaner dropdown or sub-header bar to distinguish it from the primary navigation tabs above it.

---

## 7. Feedback & Micro-Interactions

*   **Snackbar / Toast Positioning:** Anchor confirmation toasts (e.g., *"Switched primary to 'PanLatin'"*) cleanly above the bottom system navigation bar with consistent bottom margins, ensuring they do not overlap active card buttons or form inputs.
*   **Unsaved Changes Indicator:** Make the `Save` button visually distinct (e.g., highlighted accent fill vs. muted state) only when unsaved modifications exist, giving immediate visual feedback on whether the current layout state is persisted.