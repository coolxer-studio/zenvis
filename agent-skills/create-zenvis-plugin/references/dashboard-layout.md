# Dashboard Layout and Embedding

Read this reference completely whenever creating, changing, reviewing, or packaging a Zenvis `HTML_PAGE` dashboard.

- [Layout contract](#layout-contract)
- [Populated-data browser QA](#populated-data-browser-qa)

## Layout contract

Treat the runtime page as an iframe document whose effective height can be smaller than the browser window because Zenvis may reserve space for navigation, tabs, or toolbars.

- Size a screen-fitting root from its containing block. Use `height: 100%` and `min-height: 0`; avoid `100vh` and fixed root `min-height` values.
- Let fixed chrome such as headers, status bars, and KPI strips use `flex: 0 0 auto`.
- Let the main grid use the remaining height with `flex: 1 1 auto` and `min-height: 0`.
- Use `minmax(0, 1fr)` for grid rows or columns that must shrink below their contents' intrinsic size.
- Make each panel a column Flex container. Keep the panel header non-shrinking and make the body `flex: 1 1 auto; min-height: 0`.
- Put `overflow: auto` on long list, table, matrix, or event bodies. Keep page-level vertical scrolling disabled only when the dashboard is explicitly designed to fit one screen.
- Do not set `height: 100%` on a panel body that has a sibling header. Do not repeat header-height subtraction in multiple selectors with `calc()`.
- Check later specialized classes such as `.trend-body`, `.matrix`, or `.event-list`; they must not override the base panel-body remaining-height contract.
- Audit every `overflow: hidden` ancestor. Use it only after proving visible bottom content remains inside its padding box.
- Give chart and canvas wrappers `min-height: 0`, redraw charts on resize, and reserve intrinsic space for legends and bottom summary cards before allocating the remaining track to the chart.

Adapt this baseline to the dashboard rather than copying it mechanically:

```css
html,
body {
  width: 100%;
  height: 100%;
  min-height: 0;
  margin: 0;
}

.dashboard {
  display: flex;
  height: 100%;
  min-height: 0;
  flex-direction: column;
}

.header,
.status,
.kpis {
  flex: 0 0 auto;
}

.grid {
  display: grid;
  min-height: 0;
  flex: 1 1 auto;
  grid-template-rows: repeat(2, minmax(0, 1fr));
}

.panel {
  display: flex;
  min-height: 0;
  overflow: hidden;
  flex-direction: column;
}

.panel-head {
  flex: 0 0 auto;
}

.panel-body {
  min-height: 0;
  flex: 1 1 auto;
}

.scroll-body {
  overflow: auto;
}
```

If the product deliberately requires document-level scrolling, document that exception and validate the intended scroll behavior instead of forcing the single-screen assertion.

## Populated-data browser QA

Do not validate layout only with loading, empty, or error states. Use actual data when available. Otherwise intercept requests or use a temporary local fixture that exercises the production render functions, and remove every fixture hook and demo value before packaging.

Populate at least:

- every chart legend and series;
- every bottom summary card and its value;
- enough matrix, table, or event rows to require internal scrolling;
- long but realistic labels, timestamps, and metadata;
- any optional error banner that changes available height.

Test at minimum:

1. `1920×1080` for full-screen use;
2. `1366×708` for a typical viewport after host navigation is deducted;
3. the actual host iframe size, or `1920×600` as a short-height stress case when that size is unknown.

For a screen-fitting dashboard, verify all of the following:

- `document.documentElement.scrollHeight <= document.documentElement.clientHeight + 1`;
- every panel body ends inside the panel's content box;
- the bottom edge of every summary value, footer, final row, or other required visible element is above its clipping ancestor's bottom padding edge;
- long collections have `scrollHeight > clientHeight` and computed vertical overflow of `auto` or `scroll` on the intended inner container;
- resizing does not leave a stale canvas size or move content below the panel;
- screenshots show complete borders and bottom values without relying only on DOM measurements.

Reload the served runtime page after source changes when hot reload is unavailable. Before handoff, remove temporary fixtures, compare the source dashboard with any runtime copy that was updated for local testing, and confirm the packaged archive contains the same final HTML.
