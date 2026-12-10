"""Install version-owned desktop and shared-mime-info declarations into a standard package."""
import xml.etree.ElementTree as ET

from recipes import identifier


def stage_desktop_metadata(stage, lock):
    for entry in lock.get('desktopEntries', []):
        desktop = identifier(entry['desktopId'], r'[A-Za-z0-9._-]+\.desktop')
        path = stage / 'usr/share/applications' / desktop
        fields = {'MimeType': ';'.join(entry['mimeTypes']) + ';'}
        if 'exec' in entry:
            fields['Exec'] = entry['exec']
        lines = []
        main = False
        for line in path.read_text().splitlines():
            if line.startswith('['):
                if main:
                    lines.extend(f'{key}={value}' for key, value in fields.items())
                    fields.clear()
                main = line == '[Desktop Entry]'
            key = line.partition('=')[0]
            if main and key in fields:
                line = f'{key}={fields.pop(key)}'
            lines.append(line)
        if main:
            lines.extend(f'{key}={value}' for key, value in fields.items())
        path.write_text('\n'.join(lines) + '\n')
    definitions = lock.get('mimeDefinitions', [])
    if definitions:
        root = ET.Element('mime-info', xmlns='http://www.freedesktop.org/standards/shared-mime-info')
        for row in definitions:
            mime = ET.SubElement(root, 'mime-type', type=row['type'])
            ET.SubElement(mime, 'comment').text = row['comment']
            for pattern in row['globs']:
                ET.SubElement(mime, 'glob', pattern=pattern)
        path = stage / 'usr/share/mime/packages' / (lock['package']['name'] + '.xml')
        path.parent.mkdir(parents=True, exist_ok=True)
        ET.indent(root)
        ET.ElementTree(root).write(path, encoding='utf-8', xml_declaration=True)
