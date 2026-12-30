// Makes the map styles of the apps: map-dark.json and map-light.json.
//
// The shapes of roads, water and names come from the "positron" style of OpenFreeMap. This
// script gives it Velocity's colours, leaves out what riders don't need, and adds the line of
// the route. The apps only fill in where the route goes.
//
// Run it with `node map-style/make.mjs` after changing a colour, and commit the result.

import { mkdirSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const BASE = "https://tiles.openfreemap.org/styles/positron";
const FOLDERS = ["../ios/Velocity/Resources/", "../android/app/src/main/assets/"];

const THEMES = {
  dark: {
    land: "#1d1330", green: "#2a1c48", town: "#231739", building: "#2b1f45",
    water: "#2f2a6b", road: "#6b558f", smallRoad: "#46356a", rail: "#3a2b58",
    border: "#8472a8", text: "#d9cdee", smallText: "#ab9bc6", waterText: "#9fa3e8",
    route: ["#b79bff", "#dd9bee", "#f29be0", "#ffc596"], glow: 0.75,
  },
  light: {
    land: "#ebe4f8", green: "#ddd6f7", town: "#e4dbf5", building: "#d9cff0",
    water: "#c3cdfa", road: "#ffffff", smallRoad: "#f8f4ff", rail: "#cfc4e8",
    border: "#a797cc", text: "#4a3d66", smallText: "#6f6190", waterText: "#5563b8",
    route: ["#7d4fe0", "#bb4ed6", "#e768c0", "#f59a6b"], glow: 0.45,
  },
};

const LEFT_OUT = /shield-us|shield_us|pier|aeroway|airport|dashline|ice_shelf|glacier|_casing/;

/** Names in English letters where the map has them, instead of the same name twice. */
const NAME = ["coalesce", ["get", "name:en"], ["get", "name:latin"], ["get", "name"]];

function layerColours({ id, type }, colours) {
  if (type === "background") return { "background-color": colours.land };
  if (type === "symbol") {
    const isWater = id.startsWith("water");
    const isSmall = /other|village|name-(minor|path)|state/.test(id);
    return {
      "text-color": isWater ? colours.waterText : isSmall ? colours.smallText : colours.text,
      "text-halo-color": colours.land,
      "text-halo-width": 1.4,
      "text-halo-blur": 0.4,
    };
  }
  if (type === "fill") {
    if (id === "water") return { "fill-color": colours.water };
    if (id === "building") {
      return { "fill-color": colours.building, "fill-outline-color": colours.land };
    }
    return { "fill-color": id === "landuse_residential" ? colours.town : colours.green };
  }
  if (id === "waterway") return { "line-color": colours.water };
  if (id.startsWith("boundary")) return { "line-color": colours.border };
  if (id.startsWith("railway")) return { "line-color": colours.rail };
  const isSmall = /path|minor/.test(id);
  return { "line-color": isSmall ? colours.smallRoad : colours.road };
}

function restyle(layer, colours) {
  const { "icon-image": _, ...layout } = layer.layout ?? {};
  if (layer.type === "symbol") {
    for (const key of Object.keys(layout)) if (key.startsWith("icon-")) delete layout[key];
    if (!layer.id.includes("shield")) layout["text-field"] = NAME;
  }
  return { ...layer, layout, paint: { ...layer.paint, ...layerColours(layer, colours) } };
}

function routeLayers({ route, glow }) {
  // Wider when the map is close, such as during a ride.
  const width = (times) => [
    "interpolate", ["linear"], ["zoom"], 6, 4 * times, 13, 6 * times, 16, 10 * times,
  ];
  const line = {
    type: "line", source: "route", layout: { "line-cap": "round", "line-join": "round" },
  };
  return [
    {
      id: "route-glow", ...line,
      paint: {
        "line-color": "#f07be0", "line-width": width(3), "line-blur": width(2.2),
        "line-opacity": glow,
      },
    },
    {
      id: "route", ...line,
      paint: {
        "line-width": width(1),
        "line-gradient": [
          // Never close to red, which is only for help.
          "interpolate", ["linear"], ["line-progress"],
          0, route[0], 0.35, route[1], 0.75, route[2], 1, route[3],
        ],
      },
    },
  ];
}

const reply = await fetch(BASE);
if (!reply.ok) throw new Error(`OpenFreeMap answered ${reply.status}`);
const base = await reply.json();

for (const [theme, colours] of Object.entries(THEMES)) {
  const layers = base.layers
    .filter((layer) => !LEFT_OUT.test(layer.id))
    .map((layer) => restyle(layer, colours));
  // Under the names, so they stay readable.
  layers.splice(layers.findIndex((layer) => layer.type === "symbol"), 0, ...routeLayers(colours));
  const style = {
    version: 8,
    name: `Velocity ${theme}`,
    sources: {
      openmaptiles: base.sources.openmaptiles,
      route: {
        type: "geojson", lineMetrics: true, data: { type: "FeatureCollection", features: [] },
      },
    },
    glyphs: base.glyphs,
    layers,
  };
  for (const folder of FOLDERS) {
    const path = fileURLToPath(new URL(folder, import.meta.url));
    mkdirSync(path, { recursive: true });
    writeFileSync(`${path}map-${theme}.json`, `${JSON.stringify(style, null, 1)}\n`);
  }
}
