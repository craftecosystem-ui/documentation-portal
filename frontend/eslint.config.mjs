import nextVitals from "eslint-config-next/core-web-vitals";

const NO_SELECT = { selector: "JSXOpeningElement[name.name='select']", message: "Use the Select primitive from components/ui, never a plain <select>." };
const NO_DATE_INPUT = { selector: "JSXAttribute[name.name='type'][value.value='date']", message: "Use the date picker primitive, never a native date input." };
const NO_CRAFT_TEXT = { selector: "JSXAttribute[name.name='name'][value.value=/^(craftName|newCraftName)$/]", message: "Crafts are chosen from the catalogue, never typed." };
const NO_MAP_SERVICE = "maplibre|maptiler|mapbox|leaflet|googleapis|tile\\.openstreetmap";
const NO_MAP_LITERAL = { selector: `Literal[value=/${NO_MAP_SERVICE}/i]`, message: "The coverage view draws its own shapes: no tile server and no mapping library." };
const NO_MAP_TEMPLATE = { selector: `TemplateElement[value.raw=/${NO_MAP_SERVICE}/i]`, message: "The coverage view draws its own shapes: no tile server and no mapping library." };

const config = [
  {
    ignores: [".next/**", "node_modules/**", "next-env.d.ts"]
  },
  ...nextVitals,
  {
    rules: {
      "react-hooks/set-state-in-effect": "off"
    }
  },
  {
    files: ["app/**/*.tsx", "components/**/*.tsx"],
    ignores: ["components/ui/calendar.tsx"],
    rules: {
      "no-restricted-syntax": ["error", NO_SELECT, NO_DATE_INPUT, NO_CRAFT_TEXT]
    }
  },
  {
    files: ["components/ui/calendar.tsx"],
    rules: {
      "no-restricted-syntax": ["error", NO_DATE_INPUT, NO_CRAFT_TEXT]
    }
  },
  {
    files: ["components/map/coverage/**/*.ts", "components/map/coverage/**/*.tsx", "components/map/shapeGeometry.ts"],
    rules: {
      "no-restricted-syntax": ["error", NO_SELECT, NO_DATE_INPUT, NO_CRAFT_TEXT, NO_MAP_LITERAL, NO_MAP_TEMPLATE]
    }
  }
];

export default config;
