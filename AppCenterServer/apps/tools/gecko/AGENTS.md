# Gecko window creation context

Supply parent relationships for runtime-declared chrome dialogs. Leave independent main windows unchanged. Use only an existing explicit parent or the window owning a trusted chrome UI event still being dispatched. Never infer ownership from app, menu, URI, title, PID, focus or timeout.

Forward native window creator return values, exceptions and cancel results. Never retry without a parent after failure or fake success. Keep only bounded weak references to events. Do not read keystrokes, input or document contents.

Check module, unique shared entry and archive structure during integration. Do not compare locally generated archives or modules against fixed hashes. Retest normal launch and ownership with two independent main windows on a real device. Simulations cannot replace these checks.
