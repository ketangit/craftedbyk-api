# Puzzle presets

This document gives the products that customers can order: the piece counts, the prices and the panel data of each preset. The source is `PuzzlePreset` (preset table), `PricingService` (prices) and `RefCatalog` revision 1 (the frozen copy for the ref ID). PLAN.md section 8.19 has the design. If you change the preset table, update this document.

All tiles are circular. The arc radius of the cut lines is half the tile width. All borders are 5 mm. Squares and rectangles have 4 mm corners. The material is 3 mm birch plywood.

## Pieces and prices

| Product | Difficulty | Pieces | Price, colored pieces | Price, natural pieces |
|---|---|---|---|---|
| Square Small 142 × 142 | Easy | 7 (6–8) | 18 USD | 11 USD |
| | Hard | 13 (11–14) | 21 USD | 14 USD |
| | Expert | 24 (22–26) | 25 USD | 18 USD |
| Square Medium 168 × 168 | Easy | 10 (9–11) | 25 USD | 18 USD |
| | Hard | 21 (19–23) | 28 USD | 21 USD |
| | Expert | 40 (37–42) | 32 USD | 25 USD |
| Square Large 240 × 240 | Easy | 18 (17–20) | 32 USD | 25 USD |
| | Hard | 36 (33–38) | 35 USD | 28 USD |
| | Expert | 64 (60–67) | 39 USD | 32 USD |
| Rectangle Medium 140 × 240 | Easy | 11 (9–12) | 27 USD | 20 USD |
| | Hard | 24 (22–26) | 30 USD | 23 USD |
| | Expert | 43 (41–46) | 34 USD | 27 USD |
| Rectangle Large 290 × 240 | Easy | 22 (21–24) | 38 USD | 31 USD |
| | Hard | 43 (41–45) | 41 USD | 34 USD |
| | Expert | 78 (75–81) | 45 USD | 38 USD |
| Coaster Ø120, set of 2 | Expert | 20 (18–23) for each coaster | 18 USD | 11 USD |

- Pieces: the median of 200 seeds (seeds 1 to 200). The numbers in parentheses are the 10th and 90th percentiles. One seed always gives the same count.
- Prices: the base price is for colored pieces at Easy. Hard adds 3 USD. Expert adds 7 USD. Natural pieces cost 7 USD less. The coaster has one difficulty, so it has no step. One coaster item is a set of 2 coasters with the same pattern.

## Panel and piece sizes

| Product | Difficulty | Frame | Tile | Grid | Smallest piece | Largest piece |
|---|---|---|---|---|---|---|
| Square Small 142 × 142 | Easy | 5 mm | 8.25 mm (arc radius 4.125 mm) | 16 × 16 | 1,006 mm² (14.8 tiles) | 4,341 mm² (63.8 tiles) |
| | Hard | 5 mm | 8.25 mm | 16 × 16 | 598 mm² (8.8 tiles) | 2,640 mm² (38.8 tiles) |
| | Expert | 5 mm | 8.25 mm | 16 × 16 | 326 mm² (4.8 tiles) | 1,415 mm² (20.8 tiles) |
| Square Medium 168 × 168 | Easy | 5 mm | 7.9 mm (arc radius 3.95 mm) | 20 × 20 | 1,048 mm² (16.8 tiles) | 4,605 mm² (73.8 tiles) |
| | Hard | 5 mm | 7.9 mm | 20 × 20 | 548 mm² (8.8 tiles) | 2,483 mm² (39.8 tiles) |
| | Expert | 5 mm | 7.9 mm | 20 × 20 | 299 mm² (4.8 tiles) | 1,297 mm² (20.8 tiles) |
| Square Large 240 × 240 | Easy | 5 mm | 10 mm (arc radius 5 mm) | 23 × 23 | 1,278 mm² (12.8 tiles) | 6,078 mm² (60.8 tiles) |
| | Hard | 5 mm | 10 mm | 23 × 23 | 678 mm² (6.8 tiles) | 3,178 mm² (31.8 tiles) |
| | Expert | 5 mm | 10 mm | 23 × 23 | 378 mm² (3.8 tiles) | 1,878 mm² (18.8 tiles) |
| Rectangle Medium 140 × 240 | Easy | 5 mm | 10 mm (arc radius 5 mm) | 13 × 23 | 1,178 mm² (11.8 tiles) | 6,178 mm² (61.8 tiles) |
| | Hard | 5 mm | 10 mm | 13 × 23 | 578 mm² (5.8 tiles) | 2,778 mm² (27.8 tiles) |
| | Expert | 5 mm | 10 mm | 13 × 23 | 378 mm² (3.8 tiles) | 1,578 mm² (15.8 tiles) |
| Rectangle Large 290 × 240 | Easy | 5 mm | 10 mm (arc radius 5 mm) | 28 × 23 | 1,278 mm² (12.8 tiles) | 6,378 mm² (63.8 tiles) |
| | Hard | 5 mm | 10 mm | 28 × 23 | 678 mm² (6.8 tiles) | 3,278 mm² (32.8 tiles) |
| | Expert | 5 mm | 10 mm | 28 × 23 | 378 mm² (3.8 tiles) | 1,778 mm² (17.8 tiles) |
| Coaster Ø120, set of 2 | Expert | 5 mm ring | 8 mm (arc radius 4 mm) | 14 × 14, trimmed to the 110 mm disc | 65 mm² (1.0 tile) | 1,346 mm² (21.0 tiles) |

- Size = tiles × tile width + 2 × 5 mm. Square Small and Square Medium keep the sizes 142 mm and 168 mm: their tile width makes the grid fill the space inside the border.
- Smallest and largest piece: the smallest and the largest piece of all 200 seeds, from the area of the colored piece outlines. "Tiles" is that area divided by the area of one tile (tile width × tile width). One seed has pieces between these two values, not always at them.
- Tile range (minimum and maximum tiles in one piece, `PuzzlePreset`):

| Product | Easy | Hard | Expert |
|---|---|---|---|
| Square Small 142 | 15–34 | 9–20 | 5–12 |
| Square Medium 168 | 17–39 | 9–20 | 5–11 |
| Square Large 240 | 13–30 | 7–16 | 4–10 |
| Rectangle Medium 140 × 240 | 12–28 | 6–13 | 4–7 |
| Rectangle Large 290 × 240 | 13–30 | 7–17 | 4–10 |
| Coaster Ø120 | — | — | 4–12 |

- The largest piece can be larger than the maximum of the range. At the end, the generator joins the tiles that are left into pieces.
- The smallest piece is approximately 0.2 tile smaller than the minimum of the range, because a piece outline has arcs in and out.
- Coaster: the disc edge cuts the pieces. A part on the disc edge with less area than one tile (64 mm²) joins the ring, and a neck thinner than 1 mm gets a straight cut. Thus the smallest coaster piece is one tile.
