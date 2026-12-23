# RELAY visual system

A payment wallet for a first-time customer or merchant. Put funds, recipient, amount and the next action in the first viewport. Keep research and test controls separate from the default payment. Use a real balance and receipt history from an isolated browser simulation. The authenticated operations console uses its own PostgreSQL ledger.

## Current browser design

The overview opens on a spring pool with mossy river stones and pale cherry blossoms. A separate portrait composition retains the flowers on narrow screens. The RELAY letters pick up sage water, pink petals and fine wave reflections. The wallet is always one action away, or directly available at `/#wallet`. The amount, merchant, receipt and activity all come from the local simulation. The digits on the overview are a decorative suffix derived from a synthetic opening entry.

### Opening sequence

In the 7.37-second reference clip, a bird crosses the scene before the lower controls enter around 3 seconds. Large background type follows around 5 seconds. Timing was estimated from a local 4 fps sample using `ffmpeg -i <clip> -vf "fps=4,scale=255:-1,tile=6x5:padding=2" -frames:v 1 review.jpg`. The clip stays outside the repository.

RELAY uses a shorter, skippable sequence. The timeline starts when the artwork has decoded. Projected ripples cross the pool first, the stones appear at 0.44 seconds and the buds begin opening at 1.04 seconds. The navigation and actions arrive in sequence from 2.04 seconds. The letters appear at 2.94 seconds, followed by the turning card at 3.66 seconds. The sequence ends at 4.85 seconds. These are animation cues, not device measurements. A tap on the water triggers another ripple. Returning from the wallet bypasses the intro.

The scene uses original WebP layers, a canvas for the waves, petal masks and falling petals, SVG lettering, and a WebGL card. The wallet uses the final scene only. The artwork stays close to its natural colors as the finish changes. The wallet pocket opens to show available funds, the offline portion and payments on hold. The cash counter is optional. A receipt marks a step as complete only when supported by the saved entry.

For interaction references, see [Apple's Wallet transaction history](https://support.apple.com/en-mide/105009), [Wise's transfer tracker](https://wise.com/help/articles/2452305/how-do-i-check-my-transfers-status), [Codrops on ripple effects](https://tympanus.net/codrops/2021/11/22/ripple-effect-on-a-texture-with-three-js/) and [W3C's guidance on motion preferences](https://www.w3.org/WAI/WCAG21/Understanding/animation-from-interactions).

### Motion reference review

The second set of seven videos and the follow-up critique were reviewed locally using sampled frames. The colors below are visual descriptions. The recorded demos illustrate effects and do not establish the libraries in use. Additional public references included [MotionSites](https://motionsites.ai/), [Apple Pay](https://www.apple.com/apple-pay/) and [Red Bull](https://www.redbull.com/int-en/energydrink).

|Video|What stood out|Use in RELAY|
|---|---|---|
|Headphones, 65 s|After roughly 36 s the product overlaps large type. A small finish picker and corner actions share the bottom edge.|One custom wordmark behind the metal, one action beside the finishes.|
|Background gallery, 30 s|Material grain and full-frame landscapes give depth without many layers of UI.|A central opening in the foliage and darker foreground for controls.|
|Drink cans, 18 s|Rotation isolates one object while its lighting changes.|Turn the card and shift the surrounding light when a finish changes.|
|Flight and motion tools, 23 s|Moving through pale clouds, soft camera movement, shader light.|Native scroll drives a sticky camera. The wallet uses regular page scrolling.|
|KAGE, 18 s|Dark silhouettes, moonlight, letters at a different depth from the scene.|Move scenery, wordmark and card on separate planes.|
|Surf(ace), 13 s|Red, white and black editorial type. One strong focal point per view.|Use an oversized heading and short explanation for each action.|
|Ring, 15 s|Molten gold becomes a finished object across several shots.|Keep one physical object in view as it turns to reveal the offline allowance.|
|Design critique, 30 s|Remove repeated panels, floating badges, artificial stats and bouncing decoration.|Keep the transfer form open, align labels and numbers, reserve the strongest contrast for Send.|

### Color and interaction

Midnight #030810 and white #F6F8FC frame four metal finishes. The base and highlight pairs are glacier #244F84 / #A4CFFF, copper #8A3819 / #FFC9A5, jade #176157 / #9BE1D0 and graphite #4D5258 / #D7DDE2. Receipt paper uses #F9F8F3. Status is written out beside an icon. Manrope uses tabular numerals for balances and receipts.

Three.js loads only for the overview. A beveled mesh with custom reflection and engraving shaders responds to pointer movement, swipes, taps and arrow keys. Without WebGL, a two-sided CSS version retains the controls. Reduced motion removes continuous rotation, interpolation and parallax. The selected finish stays in local storage, separate from purchase state. Each walkthrough configures the demo and waits for an explicit payment action.

## First reference set and earlier illustrated design
All seven initial local references were viewed. Times are approximate. The video palette names and swatches below describe the designs demonstrated, excluding the presenters and social media chrome. Values printed on the stills and larger swatches were transcribed. Small video labels are approximate due to compression. The separate Instagram URL was inaccessible. No source photos, code, branding, clips or audio imported.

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

### Original tokens and behavior
Use navy #0C1B36 for type, Catalina #1A3E65 for the banknote, chalk #F0D393, paper #F6F6F2 and a darker vermilion #CE361C for the primary action. Use Manrope with tabular numbers, 14–16 px UI labels, 28–34 px headings and prominent editable amounts. Space at 4, 8, 12, 16, 24, 32 and 48 px. Use an 18–24 px wallet radius, subtle elevation, thin separators and 1.8 px Lucide outlines. Keep controls reachable with keys, show focus outlines, support no-motion preferences. On phones the balance and payment stack before history. The same hues and typographic hierarchy apply to native and operator views.
