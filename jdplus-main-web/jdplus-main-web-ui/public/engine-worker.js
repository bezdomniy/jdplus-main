// Runs one instance of the JDemetra+ engine (compiled by GraalVM Web Image) in a classic worker.
const pending = [];
let handler = null;

function reply({ id, request }) {
  self.postMessage({ id, response: handler(request) });
}

self.onmessage = ({ data }) => {
  if (data.start) start(data.start);
  else if (handler) reply(data);
  else pending.push(data);
};

self.onJdplusEngine = () => {
  handler = self.jdplusEngine;
  self.postMessage({ ready: true });
  pending.splice(0).forEach(reply);
};

importScripts("engine/jdplus.js");

function start(url) {
  const config = new GraalVM.Config();
  config.wasm_path = url;
  GraalVM.run([], config).catch((error) => self.postMessage({ failure: String(error) }));
}
