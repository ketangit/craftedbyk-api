-- Curated catalog (was CatalogSeeder in fractal-forge).
insert into products (id, storefront, slug, name, description, material, price_cents, seed, ncols, nrows,
                      tile_radius, frame, frame_corner, min_piece_size, max_piece_size, shape)
values
    (1, 'CRAFTEDBYK', 'dragon-classic', 'Dragon Classic',
     'Our signature 240x240mm birch puzzle. Dragon-curve texture, around 30 winding pieces.',
     'BIRCH_PLY', 4900, 4242, 19, 19, 6.0, 6.0, 4.0, 4, 20, 'CIRCULAR'),
    (2, 'CRAFTEDBYK', 'walnut-labyrinth', 'Walnut Labyrinth',
     '300x180mm walnut hardwood with large meandering pieces. A slow, satisfying solve.',
     'WALNUT', 8900, 777, 24, 14, 6.0, 6.0, 4.0, 8, 40, 'CIRCULAR'),
    (3, 'CRAFTEDBYK', 'acrylic-aurora', 'Acrylic Aurora',
     '216x216mm clear acrylic, octagonal tile geometry. Catches the light beautifully.',
     'ACRYLIC_CLEAR', 6500, 1337, 17, 17, 6.0, 6.0, 4.0, 4, 16, 'OCTAGONAL'),
    (4, 'CRAFTEDBYK', 'pocket-fractal', 'Pocket Fractal',
     '132x132mm birch mini-puzzle. Small grid, fiendish pieces — a desk toy with teeth.',
     'BIRCH_PLY', 2900, 99, 10, 10, 6.0, 6.0, 4.0, 4, 12, 'CIRCULAR');
