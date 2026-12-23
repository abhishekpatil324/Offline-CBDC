# RELAY visual system

A payment wallet for a first-time customer or merchant. Put funds, recipient, amount and the next action in the first viewport. Keep research and test controls separate from the default payment. Use a real balance and receipt history from an isolated browser simulation. The authenticated operations console uses its own PostgreSQL ledger.

## Reference analysis
All seven local references were viewed. Times are approximate. The video palette names and swatches below describe the designs demonstrated, excluding the presenters and social media chrome. Values printed on the stills and larger swatches were transcribed. Small video labels are approximate due to compression. The separate Instagram URL was inaccessible. No source photos, code, branding, clips or audio imported.

|Reference|Palette and technique|Application|
|---|---|---|
|Feather still|Red pink #DD6E87 with dark green #224532. A two-color split and central texture|Keep botanical color on small recipient illustrations. Give financial states their own icons and text.|
|Fruit still|Atmosphere #BED1DB and rich maroon #3C0302. Light cool field, deep warm focus|Cool control fills and a dark, clear warning tone.|
|Water still|Chalky #F0D393 and Catalina #1A3E65. Split field, oblique water texture and overlapping type|Core card palette, printed texture and contrasting type.|
|Motion clip, 46.46 s|Around 3–16 s yellow and black type, GSAP timelines, staggered words, SVG shape transitions, spring green and orange accents. At 19–30 s Vanta.js particles in pink and navy, clouds in cyan and white, blue polygon backgrounds. At 31–40 s Lenis velocity scrolling, black, pink, lime and large project panels.|Sequence one transfer along a wire. Use SVG and CSS locally, preserve native scrolling, stop when idle and honor reduced motion.|
|Three treatments, 21.35 s|Around 4 s charcoal #2A2A2A and silver #C0C0C0 with signal red #E10600. Around 9 s jet black #050505, amethyst #3B0A6B, electric cyan #00E5FF. Around 15 s sage #87A96B, walnut #5A3E2B and amber approximately #C86B16. Sliding swatches introduce one spot color over monochrome imagery.|Choose one vermilion action. Ground illustrations in warmer neutrals. Avoid electric effects around money.|
|Luxury palette reel, 14.75 s|3 s Sprezza #0C2B22 #3C554E #000000 #F9F7F2, ribbed light. 5 s Ontology #643100 #974900 #CA6302 #EFE8D6, silhouettes. 7 s Fathum #162323 #376769 #E0EAE9 #FFFFFF, dimensional stationery. 8 s Hallway #0F0F0F #FCFCF5 #6D6D6D #F2F2F2, architectural type. 10 s Endosia #FF5024 #CC7240 #262422 #F4F3EF, warm paper and sharp print.|Paper canvas, ink labels, subtle card shadow and restrained green for settled entries.|
|Accent reel, 22.04 s|Around 4 s glacier blue, navy and lemon with a foreground gondola crossing display type. 8 s deep teal, cream and orange with layered coffee beans. 13 s cream, ink and orchid pink with flowers crossing the lettering. A wipe and focus change reveal each accent.|An original cable car carries a rupee across a mountain pass, suggesting payment out of coverage. Preserve clear space around amounts. The café recipient gets a hand-drawn cup.|

These are observed effects. A recorded example cannot establish the exact framework behind each site.

## Tokens and behavior
Use navy #0C1B36 for type, Catalina #1A3E65 for the banknote, chalk #F0D393, paper #F6F6F2 and a darker vermilion #CE361C for the primary action. Use Manrope with tabular numbers, 14–16 px UI labels, 28–34 px headings and prominent editable amounts. Space at 4, 8, 12, 16, 24, 32 and 48 px. Use an 18–24 px wallet radius, subtle elevation, thin separators and 1.8 px Lucide outlines. Keep controls reachable with keys, show focus outlines, support no-motion preferences. On phones the balance and payment stack before history. The same hues and typographic hierarchy apply to native and operator views.
