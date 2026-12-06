# Atelier design direction

Concept: the physical sample book and workbench of an interior architect, beside a live room view. Not a dashboard for an AI model. The chosen middle reference is the Atelier layout; preserve its restrained olive and ivory identity. Dark mode is a matte graphite sample book, not an inverted light theme or a neon developer tool.

Avoid: glows, gradients, decorative status pills, fake confidence scores, nested cards, dashboard metrics. The camera owns the central workspace. The olive accent identifies the selected tool and primary action, while tracking states use plain text and the reticle. Native Android controls, line icons, 48dp primary tap targets, 4/8dp spacing, serif brand title and readable sans-serif controls. Material samples reflect only the actual procedural wood and tile finishes; no unsupported marble, brick, or texture catalog. The bottom sheet can collapse and its content has a height cap; apply and tabs stay reachable. Both palettes use independently checked AA contrast for key text/background pairs.

Light: surface #F7F5EF, raised #EAE8E0, text #22251F, accent #515E3D.
Dark: surface #22231F, raised #2D2F29, text #F1EFE7, accent #B8C49B.

Appearance: system/light/dark, persisted; rebuild only overlays and keep camera and renderer alive. No separate model or scene reset. UI-only release; AI accuracy/performance optimizations are separate work.

External references: Anti-AI-Slop Design (https://github.com/jalaalrd/anti-ai-slop-design), especially apps, mobile, polish and slop catalogue. Adapted to native Android rather than using its web-only screenshot script. 21st.dev component references for segmented control, bottom sheet, color selection. No web React dependency.

Verification: unit tests assert text contrast and preference resolution. Device review is required for camera alignment, compact layout, large font settings, TalkBack, focus, appearance changes, and loading/error/update states; desktop web screenshots cannot verify native AR.
