import os
from PIL import Image, ImageDraw

PROJECT_DIR = r"E:\cursorProject\mc-cn-mimic"
ICON_PATH = os.path.join(PROJECT_DIR, "src", "shell", "resources", "assets", "cnmimic", "icon.png")
HUB_ICON_PATH = r"E:\cursorProject\mc-cn-hub\src\hot\resources\assets\cnhub\textures\gui\icons\cnmimic.png"
os.makedirs(os.path.dirname(ICON_PATH), exist_ok=True)


def make_icon_64():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # Obsidian dark backdrop tile
    d.rectangle([1, 1, 14, 14], fill=(16, 19, 27, 255))
    d.rectangle([0, 2, 15, 13], fill=(16, 19, 27, 255))
    d.rectangle([2, 0, 13, 15], fill=(16, 19, 27, 255))

    # Stage Microphone capsule (silver mesh + gold ring)
    d.rectangle([6, 2, 9, 6], fill=(166, 176, 194, 255))
    d.point((7, 3), fill=(96, 104, 118, 255))
    d.point((8, 4), fill=(96, 104, 118, 255))
    d.point((7, 5), fill=(96, 104, 118, 255))
    d.rectangle([6, 7, 9, 7], fill=(224, 180, 92, 255))  # Gold collar

    # Stand shaft + tripod legs
    d.rectangle([7, 8, 8, 12], fill=(92, 100, 116, 255))
    d.rectangle([4, 13, 11, 13], fill=(56, 62, 74, 255))
    d.point((3, 14), fill=(42, 46, 56, 255))
    d.point((12, 14), fill=(42, 46, 56, 255))

    # Sound waves (left cyan, right emerald)
    d.point((4, 3), fill=(86, 224, 255, 255))
    d.point((3, 4), fill=(86, 224, 255, 255))
    d.point((4, 5), fill=(86, 224, 255, 255))
    d.point((11, 3), fill=(76, 240, 162, 255))
    d.point((12, 4), fill=(76, 240, 162, 255))
    d.point((11, 5), fill=(76, 240, 162, 255))

    out = img.resize((64, 64), Image.NEAREST)
    out.save(ICON_PATH)
    print(f"[Assets] Saved 64x64 pixel-art icon: {ICON_PATH}")
    if os.path.isdir(os.path.dirname(HUB_ICON_PATH)):
        out.save(HUB_ICON_PATH)
        print(f"[Assets] Synced icon to mc-cn-hub: {HUB_ICON_PATH}")


if __name__ == "__main__":
    make_icon_64()
