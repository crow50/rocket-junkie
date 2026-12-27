-- The landing of the spacecraft or upper stage a Launch flies (issue #177, first slice of #117): Starship's ship has its own landing in
-- Launch Library 2 (`rocket.spacecraft_stage[].landing`, with the ship's name and serial number), and a crewed Dragon its splashdown.
-- Kept beside the boosters of `launch_rocket_detail` (ADR-0008) as one more JSON value: `[{ name, serialNumber, landing }]`, in LL2's
-- order, written when a detailed lookup shows it changed. Null means no detailed lookup has shown one; an empty list is LL2 saying it
-- lists none. Purely additive: the table's read-version triggers already cover an update to it (migration 0007, ADR-0007).
ALTER TABLE launch_rocket_detail ADD COLUMN spacecraft TEXT;
