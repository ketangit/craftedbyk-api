-- Presets with a 5 mm border on every size (PLAN.md section 8.19): 8.25 mm tiles on Square Small,
-- 9.875 mm tiles on Square Medium and 10 mm tiles on the other squares and rectangles. The catalog products move to the new presets.
-- The prices do not change.

-- Dragon Classic: Square Large (240 mm, 23 x 23 tiles of 10 mm), Hard (7 to 16 tiles).
update products
   set description = 'Our signature 240x240mm birch plywood puzzle with colored pieces. Hard: about 36 winding pieces.',
       ncols = 23, nrows = 23, tile_radius = 5.0, frame = 5.0, frame_corner = 4.0,
       min_piece_size = 7, max_piece_size = 16
 where id = 1;

-- Labyrinth: Rectangle Large (290 x 240 mm, 28 x 23 tiles of 10 mm), Easy (13 to 30 tiles).
update products
   set description = '290x240mm birch plywood with large meandering colored pieces. A slow, satisfying solve.',
       ncols = 28, nrows = 23, tile_radius = 5.0, frame = 5.0, frame_corner = 4.0,
       min_piece_size = 13, max_piece_size = 30
 where id = 2;

-- Pocket Fractal: Square Small (142 mm, 16 x 16 tiles of 8.25 mm), Expert (5 to 12 tiles).
update products
   set description = '142x142mm birch plywood mini-puzzle with colored pieces. Small grid, fiendish pieces: a desk toy with teeth.',
       ncols = 16, nrows = 16, tile_radius = 4.125, frame = 5.0, frame_corner = 4.0,
       min_piece_size = 5, max_piece_size = 12
 where id = 4;
