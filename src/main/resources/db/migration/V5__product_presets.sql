-- Each catalog product names its preset (PLAN.md section 8.19). The API makes the generator input
-- from the preset, so a product can also be a coaster (a round panel). Each unit that a customer
-- adds to the cart gets its own random seed (section 8.8). The seed column is the showcase seed:
-- the picture on /shop and /product.
-- The raw generator columns stay. ShopApiTest checks that they agree with the preset.

alter table products add column preset_shape varchar(32);
alter table products add column preset_size varchar(32);
alter table products add column difficulty varchar(32);

-- Dragon Classic: Square Large, Hard.
update products set preset_shape = 'SQUARE', preset_size = 'LARGE', difficulty = 'HARD' where id = 1;

-- Labyrinth: Rectangle Large, Easy.
update products set preset_shape = 'RECTANGLE', preset_size = 'LARGE', difficulty = 'EASY' where id = 2;

-- Pocket Fractal: Square Small, Expert.
update products set preset_shape = 'SQUARE', preset_size = 'SMALL', difficulty = 'EXPERT' where id = 4;

-- Twin Coasters: the coaster set (2 coasters with the same pattern), Expert, colored, 18 USD.
-- 120 mm round, 14 x 14 tiles of 8 mm, 5 mm ring, 4 to 12 tiles in each piece. The coaster has no size.
-- Showcase seed 9090: 20 pieces, the median of the preset.
insert into products (id, storefront, slug, name, description, material, price_cents, seed, ncols, nrows,
                      tile_radius, frame, frame_corner, min_piece_size, max_piece_size, shape,
                      preset_shape, preset_size, difficulty)
values (5, 'CRAFTEDBYK', 'twin-coasters', 'Twin Coasters',
        'Two 120mm round birch plywood coasters with the same colored puzzle pattern. Expert: about 20 pieces each.',
        'BIRCH_PLY_COLORED', 1800, 9090, 14, 14, 4.0, 5.0, 0.0, 4, 12, 'CIRCULAR',
        'COASTER', null, 'EXPERT');

alter table products alter column preset_shape set not null;
alter table products alter column difficulty set not null;
