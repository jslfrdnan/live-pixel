#!/usr/bin/env node
/**
 * LivePixel <-> pixelfx Asset Export Bridge
 *
 * Reads tools/pack-manifest.json, renders selected MIT-licensed pixelfx effects
 * into GPU-safe (<= 4096px) PNG sprite sheets + Aseprite-style JSON metadata,
 * and writes app/src/main/assets/pixelfx/catalog.json for Android runtime loading.
 *
 * Usage:
 *   node tools/export-livepixel-pack.mjs
 *   node tools/export-livepixel-pack.mjs --list [category]
 */

import { readFileSync, writeFileSync, mkdirSync, rmSync, existsSync } from "node:fs";
import { resolve, join, dirname } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const HERE = dirname(fileURLToPath(import.meta.url));
const PROJECT_ROOT = resolve(HERE, "..");
const MANIFEST_PATH = join(HERE, "pack-manifest.json");
const manifest = JSON.parse(readFileSync(MANIFEST_PATH, "utf8"));

const pixelfxRoot = resolve(PROJECT_ROOT, manifest.pixelfxRoot);
const customFxRoot = manifest.customFxRoot ? resolve(PROJECT_ROOT, manifest.customFxRoot) : null;
const fxlibUrl = pathToFileURL(join(pixelfxRoot, "tools", "lib", "fxlib.mjs")).href;
const { allIds, loadEffect, renderFrames, canvas } = await import(fxlibUrl);

const args = process.argv.slice(2);
if (args[0] === "--list") {
  const filterCat = args[1];
  for (const id of allIds()) {
    if (filterCat && !id.startsWith(filterCat + "/")) continue;
    const fx = await loadEffect(id);
    console.log(
      `${id.padEnd(28)} loop=${String(fx.meta.loop).padEnd(5)} size=${fx.meta.size.join("x").padEnd(9)} dur=${fx.meta.duration}s`
    );
  }
  if (customFxRoot && existsSync(customFxRoot)) {
    for (const id of allIds(customFxRoot)) {
      if (filterCat && !id.startsWith(filterCat + "/")) continue;
      const fx = await loadEffect(id, customFxRoot);
      console.log(
        `${(id + " (custom)").padEnd(28)} loop=${String(fx.meta.loop).padEnd(5)} size=${fx.meta.size.join("x").padEnd(9)} dur=${fx.meta.duration}s`
      );
    }
  }
  process.exit(0);
}

const outRoot = resolve(PROJECT_ROOT, manifest.outputDir);
const maxDim = manifest.maxAtlasDimension ?? 4096;

if (existsSync(outRoot)) {
  rmSync(outRoot, { recursive: true, force: true });
}
mkdirSync(outRoot, { recursive: true });

function computeSafeFps(fx, requestedFps) {
  const [w, h] = fx.meta.size;
  const dur = fx.meta.duration;
  let fps = Math.min(requestedFps ?? fx.meta.fps, fx.meta.fps);
  while (fps > 4) {
    const n = Math.max(1, Math.round(dur * fps) + (fx.meta.loop ? 0 : 1));
    const cols = Math.min(n, Math.max(1, Math.ceil(Math.sqrt((n * h) / w))));
    const rows = Math.ceil(n / cols);
    if (cols * w <= maxDim && rows * h <= maxDim) break;
    fps -= 1;
  }
  return fps;
}

function buildAtlas(fx, rendered, name, useBackdrop) {
  const { w, h, frames, fps } = rendered;
  const n = frames.length;
  const cols = Math.min(n, Math.max(1, Math.ceil(Math.sqrt((n * h) / w))));
  const rows = Math.ceil(n / cols);
  const atlasW = cols * w;
  const atlasH = rows * h;
  const img = canvas(atlasW, atlasH, [0, 0, 0, 0]);
  const frameEntries = [];

  frames.forEach((f, i) => {
    const x = (i % cols) * w;
    const y = Math.floor(i / cols) * h;
    img.paste(useBackdrop ? f.color : f.clear, w, h, x, y);
    frameEntries.push({
      filename: `${name} ${i}`,
      frame: { x, y, w, h },
      duration: Math.round(1000 / fps),
    });
  });

  const m = fx.meta;
  const json = {
    frames: frameEntries,
    meta: {
      app: "https://github.com/patch-gg/pixelfx",
      version: "1",
      image: `${name}.png`,
      format: "RGBA8888",
      size: { w: atlasW, h: atlasH },
      pixelfx: {
        id: fx.id,
        name: m.name,
        fps,
        loop: m.loop,
        frames: n,
        frameSize: [w, h],
        pivot: m.origin,
        columns: cols,
      },
    },
  };

  return { png: img.png(), json, atlasW, atlasH, frames: n, fps };
}

const catalog = {
  version: 1,
  backgrounds: [],
  ambient: [],
  icons: [],
  bursts: [],
};

let totalBytes = 0;

for (const role of ["backgrounds", "ambient", "icons", "bursts"]) {
  const entries = manifest[role] ?? [];
  const roleDir = join(outRoot, role);
  mkdirSync(roleDir, { recursive: true });

  for (const item of entries) {
    const fx = item.source === "custom" && customFxRoot
      ? await loadEffect(item.id, customFxRoot)
      : await loadEffect(item.id);
    const safeFps = computeSafeFps(fx, item.fps);
    const useBackdrop = item.bg && item.bg !== "none";
    const rendered = renderFrames(fx, {
      fps: safeFps,
      bg: item.bg ?? "none",
      actor: false,
      seed: item.seed,
      options: item.options,
    });

    const slug = item.id.replace(/\//g, "_");
    const atlas = buildAtlas(fx, rendered, slug, useBackdrop);
    const pngRel = `${role}/${slug}.png`;
    const jsonRel = `${role}/${slug}.json`;

    writeFileSync(join(outRoot, pngRel), atlas.png);
    const jsonBuf = Buffer.from(JSON.stringify(atlas.json));
    writeFileSync(join(outRoot, jsonRel), jsonBuf);
    totalBytes += atlas.png.length + jsonBuf.length;

    catalog[role].push({
      id: item.id,
      slug,
      label: item.label ?? fx.meta.name ?? slug,
      role,
      imageAsset: `pixelfx/${pngRel}`,
      metaAsset: `pixelfx/${jsonRel}`,
      frameWidth: rendered.w,
      frameHeight: rendered.h,
      atlasWidth: atlas.atlasW,
      atlasHeight: atlas.atlasH,
      frameCount: atlas.frames,
      fps: atlas.fps,
      loop: fx.meta.loop,
    });

    const kb = ((atlas.png.length + jsonBuf.length) / 1024).toFixed(1);
    console.log(
      `[${role.padEnd(11)}] ${item.id.padEnd(24)} ${atlas.frames}f @${atlas.fps}fps  atlas=${atlas.atlasW}x${atlas.atlasH}  ${kb} KB`
    );
  }
}

writeFileSync(join(outRoot, "catalog.json"), JSON.stringify(catalog, null, 2));
console.log(`\nExported catalog.json -> ${outRoot} (total ${(totalBytes / (1024 * 1024)).toFixed(2)} MB)`);
