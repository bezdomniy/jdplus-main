# JDemetra+ web

The user interface of JDemetra+ rebuilt as a web application. Everything runs in the browser: the data never leave the
computer of the user and no server is needed, except to serve static files.

![Seasonal adjustment of the Belgian industrial production with X-13](docs/screenshot.png)

*X-13 on one of the sample series. To try it: "File" > "Load sample data", select a series, then "Statistical methods" >
"Seasonal adjustment" > "Single analysis: X-13".*

| Module                   | Description                                                                                              |
|--------------------------|----------------------------------------------------------------------------------------------------------|
| `jdplus-main-web-engine` | JSON façade on the JDemetra+ libraries, compiled to WebAssembly by [GraalVM Web Image][1] (experimental) |
| `jdplus-main-web-ui`     | User interface (TypeScript, React)                                                                       |

## Build

The tools (JDK 21, GraalVM 25, Binaryen, Node.js) are installed by [mise](https://mise.jdx.dev). GraalVM Web Image is
only available in Oracle GraalVM, which has its own [license][2].

```shell
cd jdplus-main-web
mise trust && mise install
mise run build     # application in jdplus-main-web-ui/dist
mise run preview   # serves it on http://localhost:4173
```

| Task               | Description                                                             |
|--------------------|-------------------------------------------------------------------------|
| `mise run dev`     | Development server of the user interface (needs `mise run engine:wasm`) |
| `engine:test`      | Tests of the engine on the JVM                                          |
| `engine:wasm`      | Compilation to WebAssembly; needs about 3 GB of free memory             |

`dist` can be copied to any static web server. The server should send `.wasm` files as `application/wasm` and compress
them.

## How it works

- The engine has a single function, `String handle(String)`: a JSON request gives a JSON response. The operations are in
  `Engine`.
- The views come from the `IProcDocumentItemFactory` services of the desktop plugins: the engine asks them for the
  information to show, never for a Swing component. A view added to a desktop plugin is available in the web application
  as soon as `Payloads` knows its type of information; `EngineTest` fails otherwise.
- The specifications are edited and saved through their `InformationSet` mapping.
- Java threads are not available in WebAssembly: the user interface starts up to four engines, each in a Web Worker.
- The current workspace is saved automatically in the browser (IndexedDB).
- The workspaces are opened and saved in the format of the desktop application. The browser reads and writes the files;
  `Workspaces` converts their content with JAXB and the xml bindings of the desktop application. The classes used by JAXB
  must be declared in `reachability-metadata.json`: `WorkspaceXmlTest` fails if one is missing, because the error would
  only appear in WebAssembly.
- The user interface keeps the original files (`DesktopFiles` in `store.ts`): an item that has not been modified is
  saved as it was, and so are the items that can't be opened. What only exists in the web application (imported data) is
  in `Web/workspace.json`, in the folder of the workspace.

## Workspaces

- In Chrome and Edge, "Open workspace folder…" opens the folder that contains the xml file of a workspace, and the
  workspace is saved there. Only the modified files are written, after a copy of the previous ones with the extension
  `.bak`. A confirmation is asked if another application has modified them in the meantime.
- In the other browsers, the workspaces are opened from a zip file with the xml file and the folder of same name, and
  saved as a zip file to extract.
- A browser can't follow the links with the data files: "Refresh data from files…" asks to select them again, then finds
  the series by the name of the file and their position (xml, text) or their name (Excel).

## Differences with the desktop application

- Data come from files (csv, text, Excel `.xlsx`, JDemetra+ xml) or from the samples. Databases (JDBC, ODBC) can't be
  reached from a browser, and the SDMX providers are not available.
- The items of the plugins of the extension projects are kept in the workspaces, but they can't be opened.
- The data that are not in a workspace must be loaded from their file; a message lists the series concerned. The desktop
  application gets no link with the series imported from text files in the web application.
- The likelihood is shown as a heat map instead of a 3D surface.
- Not available: Search Everywhere, the spreadsheet profiler, the plugins of the extension projects.

[1]: https://www.graalvm.org/dev/reference-manual/web-image/
[2]: https://www.graalvm.org/downloads/
