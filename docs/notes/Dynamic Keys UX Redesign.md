# Design Document: Streamlining Dynamic Key Rules in Gboard Layout Tool

**Status:** Design Concept  
**Target Area:** `Dynamic` Tab & Key Rule Editor  

---

## 1. Current Experience & Friction Points

Configuring context-sensitive dynamic keys—whether for Latin diacritics, Indic vowel signs (matras), Arabic contextual forms, or tonal modifiers—currently involves heavy repetitive work:

1. **Repetitive One-by-One Entry:** Building a set of related transformations (like mapping 15 consonants to their dependent vowel forms or conjuncts) requires opening and saving the same rule dialog over and over.
2. **No Grouping for Related Triggers:** Many rules share the exact same output behavior across a group of characters (e.g., *"After any consonant, turn this key into a dependent vowel sign"*), yet each character must be entered as its own separate rule.
3. **Redundant Case Duplication (When Applicable):** For bicameral scripts (Latin, Cyrillic, Greek), lowercase and uppercase pairs (`a → á` and `A → Á`) double the manual labor and list size.
4. **Visual Clutter in Long Lists:** A tall stack of identical full-width cards makes it hard to scan, group, or audit keys that handle dozens of linguistic contexts.
5. **Out-of-Sight Testing:** The test sample area sits at the very bottom of the screen, making it tedious to test multi-character sequences or script-specific combinations while editing.

---

## 2. Design Vision

* **Universal Script Flexibility:** Support both 1-to-1 character pairs and **Many-to-One** character groups (essential for Indic consonants, syllabaries, and modifier systems).
* **Effortless Bulk Creation:** Turn repetitive rule building into a fast, table-based or grouped workflow.
* **High Visual Clarity:** Present rules in a compact, scannable layout that adapts to simple pairs, character groups, and multi-character sequences.
* **Immediate Feedback:** Keep a live, script-friendly preview strip accessible right inside the editing workspace.

---

## 3. Core Design Ideas

### 3.1. "Many-to-One" Trigger Groups (Character Sets)
Instead of forcing one rule per trigger character, allow a single rule to match **any character in a set**.

* **The Idea:** A user can enter multiple trigger characters into one rule (e.g., `after=[क, ख, ग, घ, ...]` → output `ा` or `्`), or pick from built-in script presets like *Consonants*, *Vowels*, or *Digits*.
* **Why It Matters for Non-Latin Scripts:** In abugidas (like Devanagari or Bengali) or abjads, a dynamic key often changes behavior based on *category* (e.g., any consonant preceding it) rather than a single letter. One grouped rule replaces 30+ individual rules.

---

### 3.2. Batch Rule Builder (Two-Column Matrix)
Introduce a **`+ Bulk Map`** option alongside `+ Rule` for rapidly creating multiple distinct mappings at once.

* **The Idea:** Open a clean two-column table (`Trigger` on the left, `Output` on the right) that supports single characters, multi-character sequences, or comma-separated lists.
* **Smart Case Toggle (Optional):** Keep a subtle **`Aa` Sync** option available for scripts that have uppercase/lowercase, while staying completely out of the way for unicameral scripts.
* **Concept Sketch:**
  ```text
  +-------------------------------------------------------+
  |  Batch Rule Builder                         [Apply]   |
  +-------------------------------------------------------+
  |  Rule Type: [ After Character(s) (after=) v ]         |
  |  Options:   [ ] Match Case (Aa)   [x] Group Triggers  |
  +-------------------------------------------------------+
  |   Trigger (Before)    |   Result (Key Output)         |
  |  ---------------------|------------------------------ |
  |   [ क, ख, ग, घ      ] |   [ ा               ]  [ x ]  |
  |   [ अ               ] |   [ आ               ]  [ x ]  |
  |   [ ই               ] |   [ ঈ               ]  [ x ]  |
  |   [ a               ] |   [ á  (Aa)         ]  [ x ]  |
  |   [ + Add Row ]       |                               |
  +-------------------------------------------------------+
  ```

---

### 3.3. Adaptive Compact Rule Layout
Replace the uniform stack of tall cards with an adaptive layout that scales cleanly with rule complexity:

* **Compact Pills (2-Column Grid):** Simple 1-to-1 rules sit side-by-side as crisp, glanceable pills:
  ```text
  [ অ → আ ]       [ ই → ঈ ]
  [ ক → ক্ষ ]      [ a → á  Aa ]
  ```
* **Grouped Cards (Full-Width):** Rules with multiple triggers (like a consonant set) expand cleanly to show a preview of the trigger group (`after=[ক, খ, গ... +28] → া`) with a tap-to-expand view.
* **Quick Inline Editing:** Tapping any pill or card opens a lightweight popover right in place to tweak triggers or outputs without losing scroll position.

---

### 3.4. Script-Aware "1-Tap Packs" Preview
Expand **`1-Tap Packs / Bulk Rules`** beyond Latin accents to include common non-Latin patterns (such as *Vowel Signs / Matras*, *Conjunct / Halant Helpers*, *Contextual Forms*, and *Diacritic Stacks*).

* **The Idea:** Selecting a pack loads its rules into the **Batch Rule Builder** first so creators can inspect, customize, or trim characters to fit their specific language orthography before applying.

---

### 3.5. Pinned Live Preview Strip (With Sequence Support)
Pin a compact, collapsible test bar near the top of the `Dynamic` tab.

* **The Idea:** Users can type or paste a sample string (including multi-character syllables or combined marks) into a mini input box and immediately watch the adjacent keycap update in real time—making it effortless to verify complex script shaping and contextual triggers on the spot.

---

## 4. Before & After Comparison

| Experience | Current Design | Proposed Design |
| :--- | :--- | :--- |
| **Consonant-group rules (e.g., 30+ letters)** | 30+ separate modal entries | 1 rule with a grouped trigger set |
| **Distinct character pairs** | Repeated pop-up dialogs | Single Batch Rule Builder table |
| **Bicameral scripts (Latin, Cyrillic, etc.)** | Separate lowercase & uppercase rules | Optional `Aa` case-sync per row |
| **Rule list footprint** | Tall stack of identical cards | Compact 2-column pills + expandable group cards |
| **Testing complex scripts** | Scroll down to test samples | Instant live preview strip at the top |