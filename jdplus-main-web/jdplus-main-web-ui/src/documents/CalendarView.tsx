import type { CalendarDefinition, ChainedCalendar, CompositeCalendar, Holiday, NationalCalendar } from "../model";
import { updateContext, useStore } from "../store";

const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];
const DAYS = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
const TYPES: Record<Holiday["type"], { label: string; value: Holiday }> = {
  fixed: { label: "Fixed day", value: { type: "fixed", month: 1, day: 1, weight: 1 } },
  easter: { label: "Easter related", value: { type: "easter", offset: 1, weight: 1 } },
  weekday: { label: "Week day of a month", value: { type: "weekday", month: 9, place: 1, weekday: 1, weight: 1 } },
  single: { label: "Single date", value: { type: "single", date: "2020-01-01", weight: 1 } },
  event: { label: "Predefined holiday", value: { type: "event", event: "NewYear", offset: 0, weight: 1 } },
};
const EVENTS: Record<string, string> = {
  NewYear: "New Year", ShroveMonday: "Shrove Monday", ShroveTuesday: "Shrove Tuesday", AshWednesday: "Ash Wednesday", Easter: "Easter", MaundyThursday: "Maundy Thursday",
  GoodFriday: "Good Friday", EasterMonday: "Easter Monday", Ascension: "Ascension", Pentecost: "Pentecost", CorpusChristi: "Corpus Christi", WhitMonday: "Whit Monday",
  MayDay: "May Day", Assumption: "Assumption", LaborDay: "Labor Day", Halloween: "Halloween", AllSaintsDay: "All Saints", Armistice: "Armistice",
  ThanksGiving: "Thanksgiving", Christmas: "Christmas",
};
const COMMON: [string, Holiday][] = [
  ["New Year", { type: "fixed", month: 1, day: 1 }], ["Good Friday", { type: "easter", offset: -2 }], ["Easter Monday", { type: "easter", offset: 1 }],
  ["May Day", { type: "fixed", month: 5, day: 1 }], ["Ascension", { type: "easter", offset: 39 }], ["Whit Monday", { type: "easter", offset: 50 }],
  ["Corpus Christi", { type: "easter", offset: 60 }], ["Assumption", { type: "fixed", month: 8, day: 15 }], ["All Saints", { type: "fixed", month: 11, day: 1 }],
  ["Armistice", { type: "fixed", month: 11, day: 11 }], ["Christmas", { type: "fixed", month: 12, day: 25 }], ["Boxing Day", { type: "fixed", month: 12, day: 26 }],
];

interface Props<T> {
  calendar: T;
  save: (value: T) => void;
}

export function CalendarView({ name }: { name: string }) {
  const { workspace } = useStore();
  const calendar = workspace.calendars[name] ?? { holidays: [] };
  const save = (value: CalendarDefinition) => void updateContext((ws) => void (ws.calendars[name] = value));
  if ("chained" in calendar) return <Chained calendar={calendar} save={save} others={otherCalendars(workspace.calendars, name)} />;
  if ("composite" in calendar) return <Composite calendar={calendar} save={save} others={otherCalendars(workspace.calendars, name)} />;
  return <National calendar={calendar} save={save} />;
}

/** A calendar can't be defined with itself, even indirectly. */
function otherCalendars(calendars: Record<string, CalendarDefinition>, name: string): string[] {
  const visited = new Set<string>();
  const uses = (other: string): boolean => {
    if (visited.has(other)) return false;
    visited.add(other);
    const o = calendars[other];
    const items = !o || "holidays" in o ? [] : "chained" in o ? o.chained : o.composite.map((item) => item.calendar);
    return other === name || items.some(uses);
  };
  return Object.keys(calendars).filter((o) => {
    visited.clear();
    return !uses(o);
  });
}

function CalendarSelect({ label, value, others, onChange }: { label: string; value: string; others: string[]; onChange: (value: string) => void }) {
  return (
    <select aria-label={label} value={value} onChange={(event) => onChange(event.target.value)}>
      {!others.includes(value) && <option value={value}>{value || "Select a calendar…"}</option>}
      {others.map((o) => <option key={o}>{o}</option>)}
    </select>
  );
}

function Chained({ calendar, save, others }: Props<ChainedCalendar> & { others: string[] }) {
  const { chained: [first, second], date } = calendar;
  return (
    <div className="column">
      <div className="toolbar"><b>Chained calendar</b></div>
      <div className="scroll">
        <p className="field-row"><CalendarSelect label="First calendar" value={first} others={others} onChange={(o) => save({ ...calendar, chained: [o, second] })} /> until</p>
        <p className="field-row"><input type="date" aria-label="date" value={date} onChange={(event) => event.target.value && save({ ...calendar, date: event.target.value })} />, then</p>
        <p className="field-row"><CalendarSelect label="Second calendar" value={second} others={others} onChange={(o) => save({ ...calendar, chained: [first, o] })} /></p>
      </div>
    </div>
  );
}

function Composite({ calendar, save, others }: Props<CompositeCalendar> & { others: string[] }) {
  const items = calendar.composite;
  const set = (index: number, change: Partial<(typeof items)[number]>) => save({ composite: items.map((o, i) => (i === index ? { ...o, ...change } : o)) });
  const available = others.filter((o) => !items.some((item) => item.calendar === o));
  return (
    <div className="column">
      <div className="toolbar">
        <b>Composite calendar</b>
        <button disabled={available.length === 0} onClick={() => save({ composite: [...items, { calendar: available[0], weight: 1 }] })}>+ Calendar</button>
      </div>
      <div className="scroll">
        <table className="list form">
          <thead><tr><th>Calendar</th><th>Weight</th><th /></tr></thead>
          <tbody>
            {items.map((o, i) => (
              <tr key={i}>
                <td><CalendarSelect label="Calendar" value={o.calendar} others={others} onChange={(value) => set(i, { calendar: value })} /></td>
                <td><input type="number" aria-label="weight" min={0} step="any" value={o.weight} onChange={(event) => event.target.validity.valid && event.target.value !== "" && set(i, { weight: Number(event.target.value) })} /></td>
                <td><button aria-label="Remove" onClick={() => save({ composite: items.filter((_, k) => k !== i) })}>✕</button></td>
              </tr>
            ))}
          </tbody>
        </table>
        {items.length === 0 && <div className="message">Add the calendars and their weights</div>}
      </div>
    </div>
  );
}

function National({ calendar, save: saveCalendar }: Props<NationalCalendar>) {
  const { holidays } = calendar;
  const save = (value: Holiday[]) => saveCalendar({ ...calendar, holidays: value });
  const set = (index: number, change: Partial<Holiday>) => save(holidays.map((o, i) => (i === index ? { ...o, ...change } : o)));

  const number = (o: Holiday, i: number, key: "day" | "offset" | "weight", min: number, max: number, step = 1) => (
    <input type="number" aria-label={key} min={min} max={max} step={step} value={o[key] ?? 1}
      onChange={(event) => event.target.validity.valid && event.target.value !== "" && set(i, { [key]: Number(event.target.value) })} />
  );
  const month = (o: Holiday, i: number) => <select aria-label="Month" value={o.month} onChange={(event) => set(i, { month: Number(event.target.value) })}>{MONTHS.map((m, k) => <option key={m} value={k + 1}>{m}</option>)}</select>;
  const date = (o: Holiday, i: number, key: "date" | "start" | "end") => <input type="date" aria-label={key} value={o[key] ?? ""} onChange={(event) => (key !== "date" || event.target.value) && set(i, { [key]: event.target.value || undefined })} />;

  return (
    <div className="column">
      <div className="toolbar">
        <select value="" aria-label="Add a common holiday" onChange={(event) => save([...holidays, { weight: 1, ...COMMON[Number(event.target.value)][1] }])}>
          <option value="" disabled>Add a common holiday…</option>{COMMON.map(([label], i) => <option key={label} value={i}>{label}</option>)}
        </select>
        {Object.entries(TYPES).map(([key, { label, value }]) => <button key={key} onClick={() => save([...holidays, value])}>+ {label}</button>)}
        <label title="Removes the long term mean of the regression variables"><input type="checkbox" checked={calendar.mean !== false} onChange={(event) => saveCalendar({ holidays, ...(!event.target.checked && { mean: false }) })} /> Mean correction</label>
      </div>
      <div className="scroll">
        <table className="list form">
          <thead><tr><th>Type</th><th>Definition</th><th>Weight</th><th>Valid from</th><th>Valid until</th><th /></tr></thead>
          <tbody>
            {holidays.map((o, i) => (
              <tr key={i}>
                <td>{TYPES[o.type].label}</td>
                <td>
                  {o.type === "fixed" && <>{number(o, i, "day", 1, 31)} {month(o, i)}</>}
                  {o.type === "easter" && <>Easter + {number(o, i, "offset", -100, 100)} days <label><input type="checkbox" checked={!!o.julian} onChange={(event) => set(i, { julian: event.target.checked })} /> Julian</label></>}
                  {o.type === "weekday" && (
                    <>
                      <select aria-label="Place" value={o.place} onChange={(event) => set(i, { place: Number(event.target.value) })}>{[[1, "first"], [2, "second"], [3, "third"], [4, "fourth"], [-1, "last"]].map(([k, label]) => <option key={k} value={k}>{label}</option>)}</select>{" "}
                      <select aria-label="Week day" value={o.weekday} onChange={(event) => set(i, { weekday: Number(event.target.value) })}>{DAYS.map((d, k) => <option key={d} value={k + 1}>{d}</option>)}</select> of {month(o, i)}
                    </>
                  )}
                  {o.type === "single" && date(o, i, "date")}
                  {o.type === "event" && (
                    <>
                      <select aria-label="Holiday" value={o.event} onChange={(event) => set(i, { event: event.target.value })}>{Object.entries(EVENTS).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select>
                      {" + "}{number(o, i, "offset", -100, 100)} days <label><input type="checkbox" checked={!!o.julian} onChange={(event) => set(i, { julian: event.target.checked })} /> Julian</label>
                    </>
                  )}
                </td>
                <td>{number(o, i, "weight", 0, 1, 0.1)}</td>
                <td>{o.type !== "single" && date(o, i, "start")}</td>
                <td>{o.type !== "single" && date(o, i, "end")}</td>
                <td><button aria-label="Remove" onClick={() => save(holidays.filter((_, k) => k !== i))}>✕</button></td>
              </tr>
            ))}
          </tbody>
        </table>
        {holidays.length === 0 && <div className="message">Add the holidays of the calendar</div>}
      </div>
    </div>
  );
}
