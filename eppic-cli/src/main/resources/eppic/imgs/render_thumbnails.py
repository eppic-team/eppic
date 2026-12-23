# Renders all the interface and assembly thumbnails of one entry, in one PyMOL process.
#
# Run by eppic.imgs.PymolThumbnailRenderer as
#     EPPIC_THUMBNAIL_SPEC=<spec.json> pymol -cq render_thumbnails.py
# The spec (written from eppic.imgs.ThumbnailSpec) holds:
#     coordFile: the asymmetric unit (BinaryCIF), loaded once
#     outDir:    where to write the pngs
#     images:    [{type, id, fileName, copies: [{source, chain, color, matrix}]}]
# Each image is assembled from copies of the asymmetric unit's chains (each with everything that has its
# author chain id, i.e. its ligands too), transformed by their operator (row-major homogeneous 4x4, Cartesian)
# and renamed, so that chain names and colours are the ones the CLI uses (eppic.PymolRunner).
#
# The style is the one of eppic.PymolRunner. Changing it here needs ThumbnailSpec.RENDER_VERSION bumped, so
# that the images already rendered are redone.
#
# Needs PyMOL 3.1+ built with msgpack-c (for BinaryCIF: the prebuilt conda-forge and pip ones aren't, see the
# Dockerfile) and PIL in PyMOL's python.

import io
import json
import os
import sys
import traceback

from pymol import cmd

THUMBNAIL_SIZE = 75
PNG_PALETTE_COLORS = 256
AU = "eppic_au"
IMG = "eppic_img"


def palette_png(path):
    """Writes the current (already ray traced) image as an 8-bit palette png, as PymolRunner.appendPalettePng."""
    from PIL import Image

    # Image.Quantize exists from Pillow 9.1, the bare constant in all versions but deprecated in some
    fast_octree = getattr(getattr(Image, "Quantize", Image), "FASTOCTREE")
    Image.open(io.BytesIO(cmd.png(None))).convert("RGBA").quantize(
        PNG_PALETTE_COLORS, method=fast_octree
    ).save(path, optimize=True)


def keep_first_altloc():
    """Removes all alternate locations but the first of each residue.

    Not simply "not alt ''+A": some residues, or whole chains, only have other ones (e.g. B or C). And in some
    BinaryCIF files with no alternate locations the column is written as integers, which PyMOL reads as alt 0
    for the whole structure.
    """
    alts = {}
    cmd.iterate(
        f"{AU} and not alt ''",
        "alts.setdefault((segi, chain, resi), set()).add(alt)",
        space={"alts": alts},
    )
    if not alts:
        return
    first = {residue: min(a) for residue, a in alts.items()}
    # the occupancy isn't used for anything else
    cmd.alter(
        f"{AU} and not alt ''",
        "q = 1 if alt == first[(segi, chain, resi)] else -1",
        space={"first": first},
    )
    cmd.remove(f"{AU} and not alt '' and q < 0")


def build_image(image):
    """Makes the IMG object out of the image's chain copies."""
    cmd.delete(IMG)
    names = []
    for i, copy in enumerate(image["copies"]):
        name = f"eppic_copy{i}"
        cmd.create(name, f"{AU} and chain {copy['source']}", 1, 1)
        if cmd.count_atoms(name) == 0:
            raise ValueError(
                f"{image['fileName']}: no atoms for chain {copy['source']} in the asymmetric unit"
            )
        if copy.get("matrix") is not None:
            cmd.transform_selection(name, copy["matrix"], homogenous=1)
        cmd.alter(name, f"chain={copy['chain']!r}")
        names.append(name)
    # merges the copies into one object
    cmd.create(IMG, " or ".join(names))
    for name in names:
        cmd.delete(name)
    cmd.disable(AU)


def render(image, out_dir):
    build_image(image)
    is_interface = image["type"] == "interface"

    if is_interface:
        cmd.orient(IMG)
    else:
        # assembly coordinates are pre-transformed: looking down z, as PymolRunner.queueAssemblyPng
        cmd.set_view(
            (1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, -1000, 0, 0, 0, 500, 1500, -20)
        )
        cmd.zoom(IMG, complete=1, buffer=5)

    cmd.bg_color("white")
    cmd.hide("everything", IMG)
    cmd.show("ribbon", IMG)
    cmd.set("ribbon_radius", 2)
    cmd.set("dash_length", 100)
    cmd.set("dash_radius", 2)
    cmd.set("ray_trace_gain", 0)
    cmd.set("ray_trace_disco_factor", 1)
    if is_interface:
        cmd.show("sticks", f"{IMG} and org")

    for copy in image["copies"]:
        cmd.color(copy["color"], f"{IMG} and chain {copy['chain']}")

    cmd.set("ray_opaque_background", 0)
    cmd.set("ray_trace_mode", 0)
    cmd.viewport(THUMBNAIL_SIZE, THUMBNAIL_SIZE)
    cmd.ray()
    palette_png(os.path.join(out_dir, image["fileName"]))


def main():
    with open(os.environ["EPPIC_THUMBNAIL_SPEC"]) as f:
        spec = json.load(f)

    cmd.load(spec["coordFile"], AU)
    # a failed load doesn't raise, e.g. a PyMOL built without msgpack-c just says it has no BinaryCIF support
    if AU not in cmd.get_names("objects") or cmd.count_atoms(AU) == 0:
        raise ValueError(
            f"Could not load {spec['coordFile']}: does this PyMOL read BinaryCIF (needs msgpack-c)?"
        )
    # what the CLI's coordinate files don't have: water, hydrogens, alternate locations other than the first
    cmd.remove(f"{AU} and (solvent or hydro)")
    keep_first_altloc()

    for image in spec["images"]:
        render(image, spec["outDir"])


try:
    main()
except Exception:
    traceback.print_exc()
    sys.stderr.flush()
    cmd.quit(1)
