// Runner protocol (same as rea-games): a case {tape, inputs, initial?} on stdin, {trace, tapeUsed} on stdout.
import { MergeGame } from "./x2.mjs";

const c = JSON.parse(await new Promise((r) => { let s = ""; process.stdin.on("data", (d) => (s += d)).on("end", () => r(s)); }));
let used = 0;
const rng = () => { if (used >= c.tape.length) throw new Error("port asked for more random numbers than the tape has"); return c.tape[used++]; };
const g = new MergeGame({ rng });
if (c.initial) g.load(c.initial);
const trace = [g.snapshot()];
for (const i of c.inputs) {
  if (i.t === "drop") g.drop(i.c);
  else if (i.t === "restart") g.restart();
  trace.push(g.snapshot());
}
process.stdout.write(JSON.stringify({ trace, tapeUsed: used }));
