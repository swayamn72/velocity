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
  light: {
    land: "#f3f3f0", green: "#dcebd5", town: "#ecece8", building: "#e6e6e1",
    water: "#bcdaea", road: "#ffffff", smallRoad: "#ffffff", rail: "#dcdcd6",
    border: "#b9b9b3", text: "#3c3c39", smallText: "#6d6d68", waterText: "#4f7f9b",
    route: "#161616", routeEdge: "#ffffff",
  },
  dark: {
    land: "#0f0f0f", green: "#15211a", town: "#161616", building: "#1c1c1c",
    water: "#122733", road: "#3b3b3b", smallRoad: "#292929", rail: "#242424",
    border: "#4a4a48", text: "#b5b5b0", smallText: "#8c8c87", waterText: "#6f9db5",
    route: "#ffffff", routeEdge: "#0c0c0c",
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

/** One thick line in the colour of the text, with an edge that keeps it apart from the roads. */
function routeLayers({ route, routeEdge }) {
  // Wider when the map is close, such as during a ride.
  const width = (times) => [
    "interpolate", ["linear"], ["zoom"], 6, 4 * times, 13, 6 * times, 16, 10 * times,
  ];
  const line = {
    type: "line", source: "route", layout: { "line-cap": "round", "line-join": "round" },
  };
  return [
    {
      id: "route-edge", ...line,
      paint: { "line-color": routeEdge, "line-width": width(1.7), "line-opacity": 0.9 },
    },
    { id: "route", ...line, paint: { "line-color": route, "line-width": width(1) } },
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
        type: "geojson", data: { type: "FeatureCollection", features: [] },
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
