Please implement Captive Portal Hotspot in the Material 3 Expressive design language. Root-App, die für den Android-Hotspot ein Captive Portal bereitstellt: Clients werden bis zum Login auf eine Portal-Seite umgeleitet.
Target a portrait phone screen (412×892dp), supporting both light and dark mode and following the device's system setting.
Build it for Android, as a native app.
The layout below is a rough sketch that conveys intent, not a finished spec. Do not reproduce it as a static picture; build the complete, usable app that this kind of product is normally expected to be.

## Colors
Use dynamic color: on Android 12+ apply the scheme generated from the user's wallpaper (dynamicLightColorScheme / dynamicDarkColorScheme), and fall back to the colors below where it is unavailable.
The fallback theme is Coral. Set these on the Material 3 light and dark color schemes and reference every UI color through its role.
Light scheme:
- primary #984061 / onPrimary #FFFFFF / primaryContainer #FFD9E2 / onPrimaryContainer #3E001D
- secondary #74575F / secondaryContainer #F6DDE4 / onSecondaryContainer #31101D / tertiaryContainer #FFDBCA / onTertiaryContainer #2C1600
- surface #FFF8F8 / surfaceContainerLow #FCF0F2 / surfaceContainer #F6EBED / surfaceContainerHigh #F3E5E9 / surfaceContainerHighest #EEE0E3
- onSurface #201A1B / onSurfaceVariant #524346 / outline #847377 / outlineVariant #D5C2C6
- inverseSurface #352F30 / inverseOnSurface #FAEEEF / inversePrimary #FFB0C8
- error #B3261E / onError #FFFFFF / errorContainer #F9DEDC / onErrorContainer #410E0B
Dark scheme:
- primary #FEB1C9 / onPrimary #620833 / primaryContainer #7D2649 / onPrimaryContainer #FED9E4
- secondary #DFBEC7 / secondaryContainer #5B3F48 / onSecondaryContainer #FCDAE3 / tertiaryContainer #5E402C / onTertiaryContainer #FFDBC6
- surface #181213 / surfaceContainerLow #201A1C / surfaceContainer #241E20 / surfaceContainerHigh #2E282A / surfaceContainerHighest #393335
- onSurface #E8E1E3 / onSurfaceVariant #D4C2C7 / outline #9D8D91 / outlineVariant #514347
- inverseSurface #E8E1E3 / inverseOnSurface #352F30 / inversePrimary #984061
- error #F2B8B5 / onError #601410 / errorContainer #8C1D18 / onErrorContainer #F9DEDC

## Shape, type and motion
- Corners follow the M3 Expressive defaults (pill buttons, 20dp cards, 28dp dialogs).
- Use Roboto as the typeface. Typography uses the standard M3 weights.
- Motion uses MotionScheme.expressive(): a light spring bounce on transitions and state changes.

## Layout
There are 5 screens: "Start", "Geräte", "Portal-Design", "Einstellungen", "Portal-Design copy".

Zeigt den Hotspot-Status, startet/stoppt das Portal und listet zuletzt verbundene Geräte.
The "Start" screen, from top to bottom (overlapping parts are called out as such):
- Near the top: a top app bar titled "Captive Portal".
- Near the top: a filled card (140dp tall) with the headline "Hotspot aktiv" and the body "3 Geräte verbunden · 1 wartet auf Login".
- In the middle: a filled button "Portal starten" with a power_settings_new icon (380dp wide).
- In the middle, aligned left: bold text "Zuletzt verbunden" at 16sp.
- In the middle: a list of 3 items, top to bottom: "Pixel 7a" with supporting text "AA:BB:CC:11:22:33 · Authentifiziert", a leading smartphone icon, a trailing check_circle icon; "Unbekanntes Gerät" with supporting text "DE:AD:BE:EF:00:01 · Wartet auf Login", a leading devices_other icon, a trailing lock icon; "iPad" with supporting text "11:22:33:44:55:66 · Authentifiziert", a leading tablet_mac icon, a trailing check_circle icon.
- Near the bottom: a navigation bar with 4 destinations: "Start" (home), "Geräte" (devices), "Design" (palette), "Mehr" (settings); the first one is selected.

Alle verbundenen Geräte mit MAC/IP; per Schalter kann der Zugriff manuell erlaubt oder gesperrt werden (Whitelist).
The "Geräte" screen, from top to bottom (overlapping parts are called out as such):
- Near the top: a top app bar titled "Verbundene Geräte".
- In the middle: a list of 3 items, top to bottom: "Pixel 7a" with supporting text "AA:BB:CC:11:22:33 · 192.168.43.12", a leading smartphone icon, a trailing switch (initially on); "Unbekanntes Gerät" with supporting text "DE:AD:BE:EF:00:01 · 192.168.43.34", a leading devices_other icon, a trailing switch (initially off); "iPad" with supporting text "11:22:33:44:55:66 · 192.168.43.21", a leading tablet_mac icon, a trailing switch (initially on).
- Near the bottom: a navigation bar with 4 destinations: "Start" (home), "Geräte" (devices), "Design" (palette), "Mehr" (settings); "Geräte" is selected.

Hier wird die Portal-Seite gestaltet, die Clients vor dem Login im Browser sehen.
The "Portal-Design" screen, from top to bottom (overlapping parts are called out as such):
- Near the top: a top app bar titled "Portal-Design".
- Near the top: an outlined dropdown labeled "Captive-Portal-Website" that opens a menu to pick one option (options "Default", "Custom Website", "unlabeled", initially "Default"), with a leading wifi icon.
- In the middle: an outlined text field labeled "Portal-Titel"; supporting text "z. B. „Willkommen im Café-WLAN“".
- In the middle: an outlined text field labeled "Begrüßungstext"; supporting text "Wird auf der Portal-Seite angezeigt".
- In the middle, centered: a chip group: "Lila" (selected), "Blau", "Grün", "Koralle".
- In the middle: a switch "Zugangscode erforderlich" (initially on).
- In the middle: an outlined text field labeled "Zugangscode"; supporting text "Wird Clients vor dem Login abgefragt".
- In the middle: a connected button group of 2 buttons: "Vorschau" (outlined), "Speichern" (filled).
- Near the bottom: a navigation bar with 4 destinations: "Start" (home), "Geräte" (devices), "Design" (palette), "Mehr" (settings); "Design" is selected.

Technische Einstellungen: Root-Status, Hotspot-Interface, HTTPS-Blockierung, Cleanup.
The "Einstellungen" screen, from top to bottom (overlapping parts are called out as such):
- Near the top: a top app bar titled "Einstellungen".
- In the middle: a list of 4 items, top to bottom: "Root-Zugriff" with supporting text "Erteilt (Magisk)", a leading security icon, a trailing check_circle icon; "Hotspot-Interface" with supporting text "wlan1 (automatisch erkannt)", a leading wifi icon, a trailing chevron_right icon; "HTTPS blockieren" with supporting text "Verbindungen auf Port 443 werden vor dem Login abgelehnt", a leading lock icon, a trailing switch (initially on); "Sitzungs-Timeout" with supporting text "Kein Limit", a leading timer icon, a trailing chevron_right icon.
- In the middle: a divider.
- In the middle: a outlined button "iptables-Regeln zurücksetzen" with a restart_alt icon (380dp wide).
- Near the bottom: a navigation bar with 4 destinations: "Start" (home), "Geräte" (devices), "Design" (palette), "Mehr" (settings); "Mehr" is selected.

Hier wird die Portal-Seite gestaltet, die Clients vor dem Login im Browser sehen.
The "Portal-Design copy" screen, from top to bottom (overlapping parts are called out as such):
- Near the top: a top app bar titled "Portal-Design".
- Near the top: an outlined dropdown labeled "Captive-Portal-Website" that opens a menu to pick one option (options "Default", "Custom Website", "unlabeled", initially "Custom Website"), with a leading wifi icon.
- In the middle, centered: a filled split button "Auswählen" with a add_box icon and a trailing menu segment with a down arrow; tapping the arrow opens a menu of 3 items ("Schedule send"(schedule_send), "Save draft"(save), "Share"(share)) below the button, and above it where there is no room below.
- In the middle: a divider.
- In the middle: a switch "Zugangscode erforderlich" (initially on).
- In the middle: an outlined text field labeled "Zugangscode"; supporting text "Wird Clients vor dem Login abgefragt".
- In the middle: a connected button group of 2 buttons: "Vorschau" (outlined), "Speichern" (filled).
- Near the bottom: a navigation bar with 4 destinations: "Start" (home), "Geräte" (devices), "Design" (palette), "Mehr" (settings); "Design" is selected.

## Behavior and navigation
- The "Hotspot aktiv" card Zeigt, ob der Hotspot läuft und wie viele Clients verbunden bzw. bereits authentifiziert sind.
- The "Portal starten" button is a toggle button that flips on / off with every tap (when on, the label becomes "Portal läuft" and the icon becomes stop_circle and the style becomes tonal). It also Baut die iptables-Regeln auf und startet DNS-/HTTP-Server – bzw. entfernt beim Stoppen alles wieder (Cleanup).
- The "Pixel 7a" list item opens the "Geräte" screen with a fade when tapped.
- The "Unbekanntes Gerät" list item opens the "Geräte" screen with a fade when tapped.
- The "iPad" list item opens the "Geräte" screen with a fade when tapped.
- Tapping the "Geräte" destination of the navigation bar opens the "Geräte" screen with a fade.
- Tapping the "Design" destination of the navigation bar opens the "Portal-Design" screen with a fade.
- Tapping the "Mehr" destination of the navigation bar opens the "Einstellungen" screen with a fade.
- The "Pixel 7a" list item Zugriff manuell erlauben oder sperren (trägt bzw. entfernt die IP in der Whitelist-Chain).
- Tapping the "Start" destination of the navigation bar opens the "Start" screen with a fade.
- Tapping the "Design" destination of the navigation bar opens the "Portal-Design" screen with a fade.
- Tapping the "Mehr" destination of the navigation bar opens the "Einstellungen" screen with a fade.
- The "Vorschau" button Zeigt die Portal-Seite, wie sie verbundene Clients im Browser sehen – inklusive generate_204-Umleitung.
- Tapping the "Start" destination of the navigation bar opens the "Start" screen with a fade.
- Tapping the "Geräte" destination of the navigation bar opens the "Geräte" screen with a fade.
- Tapping the "Mehr" destination of the navigation bar opens the "Einstellungen" screen with a fade.
- The "Hotspot-Interface" list item Öffnet eine manuelle Auswahl, falls die automatische Erkennung des Interfaces fehlschlägt.
- The "iptables-Regeln zurücksetzen" button Entfernt alle eigenen Firewall-Regeln und beendet den Dienst (vollständiges Cleanup).
- Tapping the "Start" destination of the navigation bar opens the "Start" screen with a fade.
- Tapping the "Geräte" destination of the navigation bar opens the "Geräte" screen with a fade.
- Tapping the "Design" destination of the navigation bar opens the "Portal-Design" screen with a fade.
- The "Vorschau" button Zeigt die Portal-Seite, wie sie verbundene Clients im Browser sehen – inklusive generate_204-Umleitung.
- Tapping the "Start" destination of the navigation bar opens the "Start" screen with a fade.
- Tapping the "Geräte" destination of the navigation bar opens the "Geräte" screen with a fade.
- Tapping the "Mehr" destination of the navigation bar opens the "Einstellungen" screen with a fade.
- The "Auswählen" split button select a Website html or zip file. Authentication system should be designed andexplained in a documentation.

## Component styles
Per-component guidance for the parts in use. The numbers are the M3 Expressive defaults: let the standard components handle whatever they already do, and adjust where the content calls for it.
- Top app bar: 64dp tall on surface, with its background extended behind the status bar (pad the top by the system inset). Title in titleLarge, 48dp icon buttons on each side. A bar named medium or large is M3's flexible top app bar: 112dp or 152dp tall, the icons in the top 64dp row and the title on its own line at the foot (headlineSmall / headlineMedium), collapsing to the small bar on scroll. The standard tint to surfaceContainer on scroll is fine.
- Cards: 20dp corners. Place each card's image area where its line says — on top, along the bottom, filling the leading or trailing side, or as a full-bleed background (a scrim fades in from the text's side: dark under light text, light under dark text). Images keep their aspect ratio and are center-cropped to fill their area. Filled uses surfaceContainerHighest, elevated uses surfaceContainerLow with a level 1 shadow, outlined has a 1dp outlineVariant border. Headline in titleMedium, body in bodyMedium. 20dp padding, 4dp between headline and body, 12dp between the image and the text.
- Buttons: medium size, 56dp tall, fully rounded (pill). Filled uses primary, tonal uses secondaryContainer, outlined has a 1dp outline border. A connected button group is a row with 3dp gaps where only the inner adjoining corners shrink to 8dp and the outer corners stay round (the M3 Expressive connected button group). A button given a height follows the M3 size scale (XS 32dp, S 40dp, M 56dp, L 96dp, XL 136dp): take the side padding, the label size and the icon size of that size, and keep the corner radius at half the height.
- Text: the specified sp size; headings on onSurface, descriptions on onSurfaceVariant, line height 1.3–1.5× the size. No ripple or press feedback on tap.
- List items: 72dp tall, 24dp leading icon (on a 40dp primaryContainer circle unless stated), headline in bodyLarge, supporting text in bodyMedium on onSurfaceVariant, on the specified background role (surfaceContainerLow unless stated). A stacked list is a vertical run with 3dp gaps, 28dp outer corners and 8dp inner corners (the M3 Expressive list treatment).
- Navigation bar: 80dp tall on surfaceContainer, with its background extended down through the gesture navigation area (pad the bottom by the system inset). The active destination shows a secondaryContainer pill indicator (64×32dp), a filled icon and a labelMedium label.
- Text fields: 56dp tall. Outlined has 16dp corners and an outline border; filled sits on surfaceContainerHighest with an underline. On focus the label floats up and the border becomes 2dp primary. Supporting text goes underneath in bodySmall.
- Chips: 32dp tall by default, with 8dp corners. A chip given a height follows the M3 size scale (XS 32dp, S 40dp, M 56dp): take the side padding, the label size and the icon size of that size. The selected state fills with secondaryContainer and shows a leading check icon. A connected chip group is a row with 3dp gaps where only the inner adjoining corners shrink to 4dp, the outer corners stay round, and every chip shares one height; it scrolls horizontally when it overflows.
- Switches: standard M3 size (52×32dp track). On is primary; off is surfaceContainerHighest with an outline border. Label on the left, switch at the trailing edge.
- Dividers: 1dp outlineVariant with 16dp horizontal insets.
- Dropdowns: look like a text field (56dp tall, outlined or filled) with a trailing arrow_drop_down icon. Implement as an exposed dropdown menu: tapping opens a menu below (surfaceContainer, 4dp corners, 48dp items) and the chosen value shows in the field.
- Split button: the M3 Expressive SplitButton. The leading segment is the main action and the trailing arrow segment opens a menu. The two segments sit 2dp apart with fully rounded outer corners and 8dp inner corners. The height follows the same XS 32 / S 40 / M 56 / L 96 / XL 136dp scale a button does, with the padding and icon that height asks for. Opening the menu rotates the arrow and rounds the segment.

## General guidance
- Work out what kind of app this is from the purpose of the screens, and implement the features such an app is normally expected to have (create, list, detail, edit, delete, search, settings, whichever apply) even where the sketch does not show them.
- Treat the data as real. Persist what the user creates on the device (Room, DataStore or similar) so it survives restarts. Do not ship dummy or sample data; show an empty state when there is nothing yet. Validate input, and confirm or report failures and deletions appropriately.
- Fill in behavior the sketch leaves out from the purpose of the screen and the labels of the parts. A button or item with no behavior specified should do what its label implies (save, send, open a detail screen, and so on), never nothing.
- The layout only needs to keep the intent (order, grouping, relative placement); sizes and spacing may be adjusted to fit the content. If something would break on a device, prefer working over matching the sketch.
- Use the standard components from Jetpack Compose material3 (latest, including the Expressive APIs); do not custom-draw parts the library provides.
- Always reference colors through the scheme roles above (primary, surfaceContainer, …) instead of hard-coded values.
- Keep 16dp screen margins and 8–16dp between parts, and use the M3 type styles (titleLarge, bodyMedium, …).
- Parts described as "in one row" must share a single Row (horizontal container) on the same line; never stack them vertically or wrap them. The row is as tall as its tallest part and the others are vertically centered in it.
- Parts described as "layered inside" a container are drawn on top of that container (a Box with the container as its background). The overlap is intentional: do not separate or reorder them for layout reasons. Later items in the description are drawn in front of earlier ones.
- Give every tappable part ripple plus a slight press-scale. "Back" plays the entry transition in reverse, and the system back gesture / button must do the same.
- Use Material Symbols Rounded for icons.
- Do not verify on an emulator or a device. When the implementation is done, produce a signed release APK as the deliverable.