# The stock brush library

ProCraft comes with 406 stock brushes in 38 sets, and with the brushes of its earlier versions in a
set of their own, Legacy, after them.

## Arabic Calligraphy · أقلام الخط العربي

Open the Brush Library and select **Arabic Calligraphy** after Pens on a fresh install. An existing library receives the new set at the end. Use Restore default brushes if you removed it. The separate `.brushset` artifact is for earlier ProCraft builds. Skip that import when the set is already present.

The long edge stays fixed on the canvas. Pull across it for the broadest stroke and along it for a hairline. Change Shape Angle in Brush Studio to match your hand. The angles below describe the digital edge clockwise from the horizontal. They are adjustable starting points. A brush shapes the ink while you draw the letters.

| Tool | القلم | Edge | Start | Use |
| --- | --- | ---: | ---: | --- |
| Naskh | قلم النسخ | 35° | 24 px | Even text with a small pressure range |
| Fine Naskh | النسخ الدقيق | 32° | 12 px | Small writing and marginal notes |
| Thuluth | قلم الثلث | 52° | 36 px | Broad curves and thin returns |
| Jali Thuluth | الثلث الجلي | 57° | 48 px | Display lettering with a crisp edge |
| Ruqah | قلم الرقعة | 44° | 24 px | Quick turns with little smoothing |
| Diwani | القلم الديواني | 38° | 24 px | Pressure-sensitive loops and tapered endings |
| Jali Diwani | الديواني الجلي | 46° | 36 px | Denser lettering with shorter tails |
| Nastaliq | قلم النستعليق | 28° | 36 px | Long sweeps and fine connections |
| Square Kufi | الكوفي المربّع | 0° | 24 px | Even horizontal and vertical bars on a grid |
| Tashkil | قلم التشكيل | 40° | 8 px | Vowel marks and small accents |
| Nuqta | نقطة الميزان | 45° | 24 px | Tap once for a diamond or drag for repeated dots |
| Dry Qalam | القصبة الجافة | 40° | 36 px | Fibre tracks on a textured ground |

The four size notches give nominal full-pressure widths of 12, 24, 36 and 48 canvas pixels. Tashkil uses 4, 8, 12 and 16 pixels. Measure by the **side** of a Nuqta diamond, not its diagonal. Use the same notch on the reed and the measuring dot.

**للكتابة** اختر أقلام الخط العربي من مكتبة الفرش. اسحب القلم بمحاذاة حافة السنّ للحصول على خط رفيع، وباتجاه عمودي عليها للحصول على أعرض أثر. اختر العلامة نفسها على منزلق الحجم للقلم ونقطة الميزان، وقِس بطول ضلع النقطة. قلم التشكيل مضبوط على ثلث العرض عند العلامة المقابلة.

These original procedural tips and settings live in `crates/core/src/stock_library/qalam.rs`. Their stock origins come after the generated sets to preserve saved brushes.

## How the other stock brushes are made

- **Settings.** Each stock brush is ProCraft's own variant of a familiar default brush type. Its
  settings are the brush studio's controls, modelled on that type, and every value is then moved by
  1% to 3%, up or down, so that no two brushes share a setting by chance and none copies another's.
  How far each value moves is fixed by the brush's name, so the library is the same in every build.
  Switches and choices stay as they are: blend modes, rendering modes and the like. So do curves,
  values of none, and values at either end of their control, where moving would change what the
  control does (no jitter stays no jitter). The brushes therefore draw a little differently from
  the types they are modelled on, as far as those small changes take them.
- **Names.** Brushes with plain descriptive names (pencil grades, Technical Pen, Soft Airbrush,
  Charcoal Block and the like) keep them. Every brush with a distinctive name has a name of its own.
- **Shapes and grains.** Every shape and grain is drawn for ProCraft, in code: our own shapes and
  patterns, given the proportions, tones and coverage each brush needs. Each is drawn the first time
  a brush needs it, and brushes that use the same one share it.
- **Previews.** The library draws each brush's preview with ProCraft's own engine, from the brush's
  own settings.

No brush file, shape or grain picture, preview or text from elsewhere is in ProCraft.

The settings live in `crates/core/src/stock_brushes.rs`, written by `write_stock_brushes` in
`crates/core/src/stock_library.rs`, which builds the brushes from them.

## Your brushes and the Legacy set

Brushes are known by where they came from, so the update changes nothing about them:

- The brushes of earlier versions ship as they were, in the Legacy set.
- A brush you changed keeps its changes.
- Artworks that remember a brush still find it.
- The first time the stock sets join a library kept by an earlier version, its sets of earlier
  brushes go into the Legacy set, after the stock sets. This only applies to sets left as they
  shipped: under their own name, and holding nothing but brushes that shipped in them. Sets you
  renamed or added brushes to stay where they are. Your tools, Recent brushes and QuickMenu
  buttons follow the brushes they were on.
- Restore default brushes puts deleted stock and Legacy brushes back where they ship.
- The Legacy set's brushes are also in [`legacy-brushes/`](../legacy-brushes), a brush set file
  for each set they first came in, to import on their own.
