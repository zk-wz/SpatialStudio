"""Qt Fcitx input contexts on the GUI bus. The Host owns composition."""
import json
import os
from pathlib import Path
import socket
import struct
import sys
import uuid

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / 'usr/lib' / ('python%d.%d' % sys.version_info[:2]) / 'site-packages'))
import gi
gi.require_version('Gio', '2.0')
from gi.repository import Gio, GLib

RUNTIME = Path('/run/spatialdesktop')
LIMIT = 65536
PORTAL = 'org.freedesktop.portal.Fcitx'
IC = 'org.fcitx.Fcitx.InputContext1'
IM = 'org.fcitx.Fcitx.InputMethod1'


def interface(name, methods):
    xml = '<node><interface name="' + name + '">'
    for method, args, results in methods:
        xml += '<method name="' + method + '">'
        for direction, types in [('in', args), ('out', results)]:
            for arg in types:
                xml += f'<arg type="{arg}" direction="{direction}"/>'
        xml += '</method>'
    return Gio.DBusNodeInfo.new_for_xml(xml + '</interface></node>').interfaces[0]


input_method = interface(IM, [('CreateInputContext', ['a(ss)'], ['o', 'ay'])])
input_context = interface(IC, [
    ('FocusIn', '', ''), ('FocusOut', '', ''), ('Reset', '', ''), ('DestroyIC', '', ''),
    ('SetCapability', 't', ''), ('SetCursorRect', 'iiii', ''),
    ('ProcessKeyEvent', 'uuubu', 'b'), ('SetSurroundingText', 'suu', ''),
    ('SetSurroundingTextPosition', 'uu', ''),
])
bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
contexts = {}
current = None
generation = 0


def publish():
    state = dict(v=1, epoch=generation, active=current is not None)
    if current:
        state.update(display=current.display, password=bool(current.flags & (1 << 3)), rect=current.rect)
    peer.sendall(json.dumps(state).encode() + b'\n')


def focus(context):
    global current, generation
    current = context
    generation += 1
    publish()


def client_display(sender, options):
    display = options.get('display', '').removeprefix('x11:')
    if not display:
        # Older Qt plugins report just "x11:" even with a valid DISPLAY.
        pid, = bus.call_sync('org.freedesktop.DBus', '/org/freedesktop/DBus',
                             'org.freedesktop.DBus', 'GetConnectionUnixProcessID',
                             GLib.Variant('(s)', (sender,)), None, Gio.DBusCallFlags.NONE,
                             1000, None).unpack()
        try:
            for field in Path(f'/proc/{pid}/environ').read_bytes().split(b'\0'):
                if field.startswith(b'DISPLAY='):
                    display = field[8:].decode('ascii', 'ignore')
                    break
        except OSError:
            return ''
    return display.rsplit(':', 1)[-1].split('.')[0]


class Context:
    def __init__(self, sender, options):
        self.sender = sender
        self.ident = uuid.uuid4()
        self.path = '/inputcontext/' + self.ident.hex
        self.display = client_display(sender, options)
        self.flags = 0
        self.rect = []
        self.widths = b''
        self.cursor = self.anchor = 0
        self.registration = bus.register_object(self.path, input_context, self.call)
        contexts[self.path] = self

    def close(self):
        if current is self:
            focus(None)
        bus.unregister_object(self.registration)
        contexts.pop(self.path, None)

    def call(self, connection, sender, path, iface, method, params, reply):
        if sender != self.sender:
            reply.return_dbus_error('org.freedesktop.DBus.Error.AccessDenied', 'Context owner')
            return
        result = None
        if method == 'FocusIn' and current is not self:
            focus(self)
        elif method == 'FocusOut' and current is self:
            focus(None)
        elif method == 'Reset' and current is self:
            focus(self)
        elif method == 'DestroyIC':
            self.close()
        elif method == 'SetCapability':
            self.flags, = params.unpack()
            if current is self:
                publish()
        elif method == 'SetSurroundingText':
            text, self.cursor, self.anchor = params.unpack()
            # Android counts UTF-16 units. Fcitx uses Unicode code points.
            self.widths = bytes(2 if ord(ch) > 0xffff else 1 for ch in text)
        elif method == 'SetSurroundingTextPosition':
            self.cursor, self.anchor = params.unpack()
        elif method == 'SetCursorRect':
            self.rect = params.unpack()
            if current is self:
                publish()
        elif method == 'ProcessKeyEvent':
            # Raw events already passed the Host's selected input method.
            result = GLib.Variant('(b)', (False,))
        reply.return_value(result)


def create(connection, sender, path, iface, method, params, reply):
    context = Context(sender, dict(params.unpack()[0]))
    reply.return_value(GLib.Variant('(oay)', (context.path, context.ident.bytes)))


def vanished(connection, sender, path, iface, signal, params):
    name, old, new = params.unpack()
    if not new:
        for context in list(contexts.values()):
            if context.sender == name:
                context.close()


def codepoints(widths, units):
    count = 0
    for width in widths:
        if units <= 0:
            break
        units -= width
        count += 1
    return count


def delete(context, before, after):
    # A single editor action also works without a surrounding-text snapshot.
    if (before, after) in ((1, 0), (0, 1)):
        keysym = 0xff08 if before else 0xffff  # BackSpace / Delete
        for release in (False, True):
            bus.emit_signal(context.sender, context.path, IC, 'ForwardKey',
                            GLib.Variant('(uub)', (keysym, 0, release)))
        return
    left, right = sorted((context.cursor, context.anchor))
    start = left - codepoints(reversed(context.widths[:left]), before)
    end = right + codepoints(context.widths[right:], after)
    if start < left or end > right:
        bus.emit_signal(context.sender, context.path, IC, 'DeleteSurroundingText',
                        GLib.Variant('(iu)', (start - context.cursor, end - start)))


def deliver(fd, condition):
    chunk = peer.recv(LIMIT)
    if not chunk:
        loop.quit()
        return False
    pending.extend(chunk)
    while b'\n' in pending:
        line, _, rest = pending.partition(b'\n')
        pending[:] = rest
        request = json.loads(line)
        if current is None or request['epoch'] != generation:
            continue
        if request['op'] == 'delete':
            delete(current, request['before'], request['after'])
            continue
        text = request['text']
        if request['op'] == 'commit':
            name = 'CommitString'
            data = GLib.Variant('(s)', (text,))
        else:
            name = 'UpdateFormattedPreedit'
            data = GLib.Variant('(a(si)i)', ([(text, 8)] if text else [], request['cursor']))
        bus.emit_signal(current.sender, current.path, IC, name, data)
    return True


endpoint = RUNTIME / 'qt-ime.sock'
endpoint.unlink(missing_ok=True)
server = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
server.bind(str(endpoint))
os.chmod(endpoint, 0o600)
server.listen(1)
peer, _ = server.accept()
if struct.unpack('3i', peer.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))[1] != int(sys.argv[1]):
    sys.exit(1)
server.close()
endpoint.unlink()
pending = bytearray()
loop = GLib.MainLoop()
bus.register_object('/org/freedesktop/portal/inputmethod', input_method, create)
bus.signal_subscribe('org.freedesktop.DBus', 'org.freedesktop.DBus', 'NameOwnerChanged',
                     None, None, Gio.DBusSignalFlags.NONE, vanished)
Gio.bus_own_name_on_connection(bus, PORTAL, Gio.BusNameOwnerFlags.NONE, None, None)
GLib.io_add_watch(peer.fileno(), GLib.PRIORITY_DEFAULT, GLib.IO_IN, deliver)
loop.run()
