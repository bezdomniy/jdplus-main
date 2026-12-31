/** Reads the files of a zip archive, by path. */
export async function unzip(file: Blob): Promise<Map<string, Uint8Array<ArrayBuffer>>> {
  const buffer = await file.arrayBuffer();
  const view = new DataView(buffer);
  const bytes = new Uint8Array(buffer);
  // the end of the central directory is only followed by a comment (at most 65535 bytes)
  let end = buffer.byteLength - 22;
  while (end >= 0 && end >= buffer.byteLength - 65557 && view.getUint32(end, true) !== 0x06054b50) end--;
  if (end < 0 || view.getUint32(end, true) !== 0x06054b50) throw new Error("Invalid zip file");
  const count = view.getUint16(end + 10, true);
  let position = view.getUint32(end + 16, true);
  if (count === 0xffff || position === 0xffffffff) throw new Error("This zip file is too large");

  const result = new Map<string, Uint8Array<ArrayBuffer>>();
  for (let i = 0; i < count; i++) {
    if (view.getUint32(position, true) !== 0x02014b50) throw new Error("Invalid zip file");
    const flags = view.getUint16(position + 8, true), method = view.getUint16(position + 10, true);
    const size = view.getUint32(position + 20, true), offset = view.getUint32(position + 42, true);
    const nameLength = view.getUint16(position + 28, true);
    const name = new TextDecoder().decode(bytes.subarray(position + 46, position + 46 + nameLength)).replaceAll("\\", "/").normalize();
    position += 46 + nameLength + view.getUint16(position + 30, true) + view.getUint16(position + 32, true);
    if (name.endsWith("/")) continue;
    if (flags & 1) throw new Error("This zip file is encrypted");
    const start = offset + 30 + view.getUint16(offset + 26, true) + view.getUint16(offset + 28, true);
    const data = bytes.subarray(start, start + size);
    if (method === 0) result.set(name, data);
    else if (method === 8) {
      const stream = new Blob([data]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
      result.set(name, new Uint8Array(await new Response(stream).arrayBuffer()));
    } else throw new Error(`${name}: unsupported compression`);
  }
  return result;
}

const CRC_TABLE = Uint32Array.from({ length: 256 }, (_, n) => {
  for (let i = 0; i < 8; i++) n = n & 1 ? 0xedb88320 ^ (n >>> 1) : n >>> 1;
  return n;
});

function crc32(data: Uint8Array): number {
  let result = 0xffffffff;
  for (const byte of data) result = CRC_TABLE[(result ^ byte) & 0xff] ^ (result >>> 8);
  return (result ^ 0xffffffff) >>> 0;
}

/** Creates a zip archive. */
export async function zip(files: Map<string, Uint8Array<ArrayBuffer>>): Promise<Blob> {
  const now = new Date();
  const time = (now.getHours() << 11) | (now.getMinutes() << 5) | (now.getSeconds() >> 1);
  const date = ((now.getFullYear() - 1980) << 9) | ((now.getMonth() + 1) << 5) | now.getDate();
  const content: BlobPart[] = [], directory: BlobPart[] = [];
  let position = 0, directorySize = 0;
  for (const [path, data] of files) {
    const name = new TextEncoder().encode(path);
    const compressed = new Uint8Array(await new Response(new Blob([data]).stream().pipeThrough(new CompressionStream("deflate-raw"))).arrayBuffer());
    // version, flags (names in utf-8), method (deflate), time, date, crc, sizes, length of the name, no extra field
    const common = new DataView(new ArrayBuffer(26));
    [20, 0x0800, 8, time, date].forEach((value, i) => common.setUint16(2 * i, value, true));
    [crc32(data), compressed.length, data.length].forEach((value, i) => common.setUint32(10 + 4 * i, value, true));
    common.setUint16(22, name.length, true);
    const end = new DataView(new ArrayBuffer(14));
    end.setUint32(10, position, true);
    content.push(new Uint8Array([0x50, 0x4b, 3, 4]), common, name, compressed);
    directory.push(new Uint8Array([0x50, 0x4b, 1, 2, 20, 0]), common, end, name);
    position += 30 + name.length + compressed.length;
    directorySize += 46 + name.length;
  }
  if (files.size >= 0xffff || position + directorySize >= 0xffffffff) throw new Error("The workspace is too large for a zip file");
  const end = new DataView(new ArrayBuffer(22));
  end.setUint32(0, 0x06054b50, true);
  end.setUint16(8, files.size, true);
  end.setUint16(10, files.size, true);
  end.setUint32(12, directorySize, true);
  end.setUint32(16, position, true);
  return new Blob([...content, ...directory, end], { type: "application/zip" });
}
