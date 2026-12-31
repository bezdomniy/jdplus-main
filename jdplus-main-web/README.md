# JDemetra+ web

The user interface of JDemetra+ rebuilt as a web application. Everything runs in the browser: the data never leave the
computer of the user and no server is needed, except to serve static files.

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
- The workspace is saved in the browser (IndexedDB) and can be saved as a file.

## Differences with the desktop application

- Data come from files (csv, text, Excel `.xlsx`, JDemetra+ xml) or from the samples. Databases (JDBC, ODBC) can't be
  reached from a browser, and the SDMX providers are not available.
- The workspaces have their own format: those of the desktop application can't be opened.
- The likelihood is shown as a heat map instead of a 3D surface.
- Not available: Search Everywhere, the spreadsheet profiler, the plugins of the extension projects.

[1]: https://www.graalvm.org/dev/reference-manual/web-image/
[2]: https://www.graalvm.org/downloads/
