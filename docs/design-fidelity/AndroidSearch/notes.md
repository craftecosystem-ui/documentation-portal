# AndroidSearch

## Android

- Shots: impl-android, -dark, -font2, composed with DataUnifiedSearch and a canned /search/unified answer (androidTest explorer/portal/DesignSearch.kt).
- Ownership: the search screens belong to the fix-0014 branch. Agreed on 2026-11-05: this branch adds the shots and a board deviation list, and fix-0014 applies the visual-only changes in both portals.
- They applied it on fix-0014 (designer-portal afed54e3, documentation-portal 0c968e96): 2dp focus ring, a round clear button, a segmented scope switch, ink "All" pill, 16dp result cards with marked words, and equal Play from / Open in data buttons.
- These shots show this branch; merging fix-0014 brings the restyle into the same shots.
- Font sizes follow the type roles (bodyLarge/bodyMedium).
