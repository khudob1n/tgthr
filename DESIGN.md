# design direction: tgthr

## voice and typography
- **lowercase everywhere:** all ui copy (app wordmark, headings, subtitles, field labels, placeholders, buttons, helper text, and error messages) is written strictly in lowercase (`со строчной буквы`).
- **typeface:** `Manrope` across android, ios, and map labels, plus `Google Sans Mono` for phone/otp inputs and step counter (both bundled in the app).

## app palette
- Use neutral grays in both system themes before a choice and for accounts with no saved choice.
- Selecting female switches to rose and red. Selecting male switches to sky blue and deep blue.
- Apply the selected palette to the CRT, backgrounds, surfaces, controls, tab bar, and tab icons. Restore the selected palette from the account after sign-in.
- Keep the map and its marker on the original Mapbox day/night styling.
- Keep error colors semantic and avoid pure black and white.

## emphasis
- Give enabled primary actions and the selected tab a soft halo in the current palette. Use a stronger halo in dark mode and a fine edge on the active tab.
- Use a narrow highlight along the rim of primary buttons. Shift it briefly on press and keep the button fill solid and saturated.
- Keep text and icons readable against the solid fill. Leave secondary actions and disabled controls without a halo.

## dials
- `Dial: ENERGY 2 / RHYTHM 2 / MOTION 1`
- One focal point per screen: high-contrast typography and CTA.
- No invented logos or decorative illustrations; use the lowercase `tgthr` wordmark with `togetha_logo.png`.
