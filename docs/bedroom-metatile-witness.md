# First visual metatile draft

This core-only candidate adds a reversible single graphic variant for the
exact Pokémon FireRed USA Rev 1 bedroom 2F. Cell (8,7) may use the existing
room variant 0x05c instead of 0x05e. The full metatile attributes must
match, including ordinary behavior, and the cell must pass the existing
elevation, event-neighborhood, and connectivity policy. It does not
expose arbitrary terrain editing, change collision, or modify the base.

The opt-in local harness accepts only the user's authorized source, a
local stock pre-save replay, and local stock mGBA source/build. It
exports and reapplies a BPS in a temporary directory, checks one changed
graphic byte and eight failures (foreign revision, protected or wrong
cell, wrong preimage, unsupported tile and output alias), verifies undo,
then runs stock and patched direct boot separately. Both still pass
through (8,7) and use the same stairs; the settled room frame changes.
The harness compares the frame by its checksum, never emits a screenshot,
and discards both the patch and the modified ROM.

No editor UI, Android instrumentation, new raster decoder, script,
encounter, or generalized map editing is validated by this harness.
