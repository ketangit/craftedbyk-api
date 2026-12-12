-- Plywood presets (PLAN.md section 8.19). The only materials are 3 mm birch plywood with natural
-- pieces (BIRCH_PLY) or colored pieces (BIRCH_PLY_COLORED). The catalog products move to preset
-- sizes and prices. Walnut and acrylic are gone, so the acrylic product is removed.

-- 2 for the coaster set: the operator cuts the file two times for each item.
alter table order_items add column units_per_item integer not null default 1;

-- Dragon Classic: Square Large (242 mm, 19 x 19, border 7), Hard (5 to 11 tiles), colored.
update products
   set description = 'Our signature 242x242mm birch plywood puzzle with colored pieces. Hard: about 36 winding pieces.',
       material = 'BIRCH_PLY_COLORED', price_cents = 3500,
       ncols = 19, nrows = 19, tile_radius = 6.0, frame = 7.0, frame_corner = 4.0,
       min_piece_size = 5, max_piece_size = 11, shape = 'CIRCULAR'
 where id = 1;

-- Labyrinth (was Walnut Labyrinth): Rectangle Large (290 x 242 mm, 23 x 19, border 7), Easy (9 to 21 tiles), colored.
update products
   set slug = 'labyrinth', name = 'Labyrinth',
       description = '290x242mm birch plywood with large meandering colored pieces. A slow, satisfying solve.',
       material = 'BIRCH_PLY_COLORED', price_cents = 3800,
       ncols = 23, nrows = 19, tile_radius = 6.0, frame = 7.0, frame_corner = 4.0,
       min_piece_size = 9, max_piece_size = 21, shape = 'CIRCULAR'
 where id = 2;

delete from products where id = 3;

-- Pocket Fractal: Square Small (142 mm, 10 x 10, border 11), Expert (2 to 6 tiles), colored.
update products
   set description = '142x142mm birch plywood mini-puzzle with colored pieces. Small grid, fiendish pieces: a desk toy with teeth.',
       material = 'BIRCH_PLY_COLORED', price_cents = 2500,
       ncols = 10, nrows = 10, tile_radius = 6.0, frame = 11.0, frame_corner = 4.0,
       min_piece_size = 2, max_piece_size = 6, shape = 'CIRCULAR'
 where id = 4;
