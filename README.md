# Puzzle Meadow — Parrot Jigsaw

Jigsaw puzzle game (tap two tiles to swap). Level 1 is 2x2, grids grow to 5x5.
Each level uses one of the 30 parrot photos in `app/src/main/assets/photos/`
(level N uses parrot ((N-1) % 30) + 1); if a photo fails to load the game falls
back to its built-in drawn scene. Stars at 25/50/75%, 3 hints per level,
hexagon section map, daily streak — all in `index.html`.

Android wrapper: Java WebView (same structure as Floofies), Gradle 8.7 /
AGP 8.5.2, AdMob TEST IDs only — replace with real IDs before any release.
