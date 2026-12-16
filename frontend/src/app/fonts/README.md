# Fonts

Both fonts are bundled so the build does not depend on Google Fonts or Adobe Fonts.

| File | Font | Licence |
|---|---|---|
| `barlow-latin-{400,500,600,700}-normal.woff2` | Barlow 5.3.1 (`@fontsource/barlow`), the main text and heading font | SIL Open Font License 1.1, `LICENSE-Barlow.txt` |
| `ibm-plex-mono-latin-{400,500}-normal.woff2` | IBM Plex Mono 5.3.2 (`@fontsource/ibm-plex-mono`), small labels and codes | SIL Open Font License 1.1, `LICENSE-IBM-Plex-Mono.txt` |

Barlow is a free grotesk in the DIN tradition. It stands in for DIN 2014, which is licensed
through Adobe Fonts and cannot be bundled. The latin subset covers Finnish and Swedish
(ä, ö, å) and the euro sign.

To update: `npm pack @fontsource/barlow @fontsource/ibm-plex-mono`, then copy the same files
from `package/files/`.
