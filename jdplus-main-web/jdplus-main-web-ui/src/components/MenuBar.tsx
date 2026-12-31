import { useEffect, useRef, useState } from "react";

export interface MenuItem {
  label: string;
  action?: () => void;
  items?: MenuItem[];
  disabled?: boolean;
}

export function MenuBar({ menus }: { menus: MenuItem[] }) {
  const [open, setOpen] = useState<number>();
  const ref = useRef<HTMLElement>(null);

  useEffect(() => {
    const close = (event: Event) => {
      if (event instanceof KeyboardEvent ? event.key === "Escape" : !ref.current?.contains(event.target as Node)) setOpen(undefined);
    };
    window.addEventListener("pointerdown", close);
    window.addEventListener("keydown", close);
    return () => {
      window.removeEventListener("pointerdown", close);
      window.removeEventListener("keydown", close);
    };
  }, []);

  const render = (items: MenuItem[]) => (
    <div className="menu" role="menu">
      {items.map((item) => item.items
        ? <div key={item.label} className="submenu" role="menuitem" aria-haspopup tabIndex={0}><span>{item.label}</span><span>▸</span>{render(item.items)}</div>
        : <button key={item.label} role="menuitem" disabled={item.disabled} onClick={() => { setOpen(undefined); item.action?.(); }}>{item.label}</button>)}
    </div>
  );

  return (
    <nav className="menu-bar" ref={ref}>
      {menus.map((menu, i) => (
        <div key={menu.label}>
          <button aria-expanded={open === i} aria-haspopup onClick={() => setOpen(open === i ? undefined : i)} onPointerEnter={() => open !== undefined && setOpen(i)}>{menu.label}</button>
          {open === i && render(menu.items!)}
        </div>
      ))}
    </nav>
  );
}
