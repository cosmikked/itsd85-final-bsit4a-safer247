# SAFER 247 logo pack

Mark: a white map pin with radio waves on a crimson tile — GPS location sent over radio.

## Colors
| Name | Hex | Use |
| --- | --- | --- |
| Crimson | `#CC2444` | Tile, accent (matches the Slate — Sentinel design system) |
| Crimson gradient | `#D92B4C` → `#A81B36` | App icon tile, top to bottom |
| Slate | `#0F172A` | Wordmark text, dark tile |
| White | `#FFFFFF` | Mark on crimson |

Wordmark: Inter ExtraBold (already converted to outlines in the SVGs, so no font is needed).

## Web (React / Vite) — copy `web/*` into `frontend/public/`
Add to `index.html` `<head>`:
```html
<link rel="icon" href="/favicon.ico" sizes="48x48">
<link rel="icon" href="/favicon.svg" type="image/svg+xml">
<link rel="apple-touch-icon" href="/apple-touch-icon.png">
<link rel="manifest" href="/site.webmanifest">
<meta name="theme-color" content="#CC2444">
```
For the header/sidebar logo use `svg/safer247-mark-crimson.svg` (light UI) or `svg/safer247-lockup-light.svg`.

## Android (Kotlin / Compose app)
Copy everything in `android/mipmap/` into `mobile/app/src/main/res/` (it contains the
`mipmap-*` folders), and `android/values/ic_launcher_background.xml` into `res/values/`.
These replace the existing `ic_launcher` files. The manifest already points at
`@mipmap/ic_launcher`; add `android:roundIcon="@mipmap/ic_launcher_round"` if it is missing.
Android 8+ uses the adaptive icon (crimson background + white foreground); older versions use the PNGs.
`play-store-icon-512.png` is the Play Console listing icon.

## iOS
`ios/AppIcon-1024.png` — full-bleed square; iOS rounds the corners itself.

## Files
- `svg/safer247-icon.svg` — rounded app icon (master)
- `svg/safer247-icon-square.svg` — full-bleed square (stores, iOS)
- `svg/safer247-icon-maskable.svg` — mark inside the Android/PWA safe zone
- `svg/safer247-icon-dark.svg` — dark tile variant
- `svg/safer247-mark-*.svg` — mark only, transparent (crimson / white / black)
- `svg/safer247-lockup-light.svg`, `-dark.svg` — icon + "SAFER 247" wordmark
- `svg/favicon.svg` — bolder version tuned for 16–32 px
