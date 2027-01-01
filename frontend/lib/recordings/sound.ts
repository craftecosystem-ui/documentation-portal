export class NoSound extends Error {
  constructor() {
    super("This video has no sound.");
  }
}

export async function soundOf(video: File, onProgress: (fraction: number) => void): Promise<File> {
  const { ALL_FORMATS, BlobSource, BufferTarget, Conversion, Input, Mp4OutputFormat, Output } = await import("mediabunny");
  const input = new Input({ source: new BlobSource(video), formats: ALL_FORMATS });
  const target = new BufferTarget();
  const conversion = await Conversion.init({
    input,
    output: new Output({ format: new Mp4OutputFormat(), target }),
    video: { discard: true }
  });
  if (!conversion.isValid || !conversion.utilizedTracks.some((track) => track.type === "audio")) throw new NoSound();
  conversion.onProgress = onProgress;
  await conversion.execute();
  if (!target.buffer) throw new NoSound();
  return new File([target.buffer], video.name.replace(/\.[^.]+$/, "") + ".m4a", { type: "audio/mp4", lastModified: video.lastModified });
}
