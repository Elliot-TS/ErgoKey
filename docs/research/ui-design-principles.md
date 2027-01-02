# UI design principles and the "AI-generated" and "stock Android" looks (M9-1)

Research for the M9 design pass. It records what established design guidance says, what people have written about the tells of generated interfaces, and what that means for ErgoKey. Sources are listed at the end; where a point is the team's own judgement and not from a source, it says so.

## 1. Principles of good UI and UX

- **Hierarchy** is the most cited principle: size, weight, colour, contrast, position and spacing decide what a person notices first. If everything competes equally, nothing leads. ([Figma](https://www.figma.com/resource-library/ui-design-principles/), [NN/g](https://www.nngroup.com/articles/principles-visual-design/))
- **Spacing carries meaning**: closer things read as related. One spacing scale used everywhere beats ad hoc gaps. ([Figma](https://www.figma.com/resource-library/ui-design-principles/))
- **Typography is a readability matter first**: size, line height and letter spacing, with few steps in the type scale. ([Creative Bloq](https://www.creativebloq.com/advice/ui-design-rules/5))
- **Contrast** is the engine of hierarchy, and colour alone is not enough for people with low vision. ([NN/g](https://www.nngroup.com/articles/principles-visual-design/))
- **Consistency** comes from shared components and patterns, so people can reuse what they learned. ([UXPin](https://www.uxpin.com/studio/blog/design-principles/))
- **Feedback**: every action gets a visible response (pressed, loading, done). ([UXPin](https://www.uxpin.com/studio/blog/design-principles/))
- **Touch targets**: about 48 dp with about 8 dp between neighbours (Google); iOS says 44 pt; NN/g's research figure is about 1 cm square. ([web.dev](https://web.dev/articles/accessible-tap-targets), [NN/g](https://www.nngroup.com/articles/touch-target-size/))

## 2. The tells of a generated ("AI slop") interface

Writers agree these are defaults nobody chose, not bad choices in themselves. A model returns the statistical middle of its training data, which for the web since about 2019 is the Tailwind and component-library look. ([DEV Community](https://dev.to/alanwest/how-to-fix-the-ai-generated-look-in-your-frontend-1ahh), [Supercharge Design](https://supercharge.design/blog/60-signs-of-ai-slop-in-ui-design), [UX Collective](https://uxdesign.cc/ai-design-isnt-ugly-it-s-fluent-and-that-s-the-problem-131b2f4eb78c), [925 Studios](https://www.925studios.co/blog/ai-slop-design-tells))

| Area | Tell |
|---|---|
| Colour | Indigo-to-violet or purple-blue gradients on buttons and accents; neon on dark; cream backgrounds as the new default |
| Type | Inter (or one similarly unchosen sans) for everything, one weight ladder |
| Layout | A centred hero and a row of three identical rounded cards, each icon, heading, text; cards inside cards; soft shadows on everything |
| Icons and effects | Emoji or sparkle icons, one thin line icon set, arrows on every button, glassmorphism, blobs |
| Copy | Generic headings and over-explained captions that could belong to any product |
| Underlying | Fluent but without a point of view: nothing that could only be this product |

The fix people agree on is not to swap one default for another but to make choices that can be explained, use the real product and its own concepts, and write copy that only fits this product. A test from the sources: would the design survive swapping the name and logo? ([21st.dev](https://21st.dev/blog/website-not-look-ai-generated), [DEV Community](https://dev.to/samareshdas/why-most-ai-generated-websites-still-feel-generic-and-what-actually-makes-a-product-feel-premium-33p2))

## 3. The tells of a stock Android app (the team's own judgement)

Default toggles, sliders, buttons, radio lists and dialogs; Roboto at default sizes; list rows of title plus grey subtitle with no variation; system-blue accents; dividers between everything; no empty states and no custom motion; screens that look like the settings app. Stock is not wrong, it just says nothing about the product.

## 4. What this means for ErgoKey

Audit of the current app against both lists (screenshots on the emulator, July–December 2026 builds):

- **Settings, picker, mapping, tutorial and about screens are a stack of white rounded cards with a blue accent, a grey caption under every title and stock switches, sliders and dialogs.** That is both lists at once: the card grid of the generated look and the toggles and dialogs of stock Android.
- **The fans and the fit box are ours**: the radial menu, the dashed box with handles, the dart hints at the real angle and the millimetre readout come from what the product is. They are the part to build the language from.
- **Copy** is mostly plain and specific, but several captions explain what the title already says.

Direction for M9-3 (to be decided and recorded there):

1. Build the visual language from the product's own shapes: circular keys, arcs, radial menus, millimetres. Use arcs and rings for controls instead of rectangles (for example a radial or arc slider for sizes, ring "knobs" for the hold time).
2. Choose a type pair on purpose (one humane text face, one tabular or mono face for the millimetre and angle readouts), bundled with the app, and a type scale of four or five sizes.
3. Replace the stock switch, slider and dialog widgets with custom ones sharing one component set; keep the touch target 48 dp.
4. Use fewer cards: group by spacing and one heading style, use full-bleed sections and the live keyboard itself as the main visual, not decorative icons.
5. One restrained palette per theme with an accent that is not indigo or purple, no gradients, real contrast checks.
6. Cut or rewrite captions that repeat the title; write copy that could only fit a one-thumb keyboard.
7. Check with the swap test (remove the name: can you tell it is this app?) and screenshot review by a subagent and the owner.

## Sources

- [Figma, UI design principles](https://www.figma.com/resource-library/ui-design-principles/)
- [NN/g, Principles of visual design](https://www.nngroup.com/articles/principles-visual-design/)
- [NN/g, Touch target size](https://www.nngroup.com/articles/touch-target-size/)
- [web.dev, Accessible tap targets](https://web.dev/articles/accessible-tap-targets)
- [UXPin, UI design principles](https://www.uxpin.com/studio/blog/design-principles/)
- [Creative Bloq, UI design rules](https://www.creativebloq.com/advice/ui-design-rules/5)
- [DEV Community, How to fix the AI-generated look in your frontend](https://dev.to/alanwest/how-to-fix-the-ai-generated-look-in-your-frontend-1ahh)
- [Supercharge Design, 60 signs of AI slop in UI design](https://supercharge.design/blog/60-signs-of-ai-slop-in-ui-design)
- [UX Collective, AI design isn't ugly, it's fluent](https://uxdesign.cc/ai-design-isnt-ugly-it-s-fluent-and-that-s-the-problem-131b2f4eb78c)
- [925 Studios, AI slop fonts and gradients](https://www.925studios.co/blog/ai-slop-design-tells)
- [21st.dev, Website not look AI generated](https://21st.dev/blog/website-not-look-ai-generated)
- [DEV Community, Why most AI-generated websites feel generic](https://dev.to/samareshdas/why-most-ai-generated-websites-still-feel-generic-and-what-actually-makes-a-product-feel-premium-33p2)
