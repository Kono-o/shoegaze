"""Bake Android's static launcher components from the four original camera vectors."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1] / 'app/src/main'
res = root/'res'
manifest = root/'AndroidManifest.xml'
xml = manifest.read_text()
xml = re.sub(r'        <!-- charms -->.*?        <!-- /charms -->\n','',xml,flags=re.S)
template = re.search(r'        <activity-alias android:name=".IconIce".*?</activity-alias>',xml,re.S)[0]
aliases = []
for name,colour in [('Classic','fg'),('Ice','ice'),('Lilac','lilac'),('Chartreuse','lime')]:
    src = (res/f'drawable/ic_{colour}.xml').read_text()
    for finish in ['Enamel','Alloy','Mesh']:
        for tilt,angle in [('Left',0),('Level',10),('Right',22)]:
            if angle == 0 and finish == 'Enamel': continue
            key = name + finish + tilt
            asset = 'sz_' + key.lower()
            pattern = ''
            if finish == 'Alloy':
                pattern = '<path android:fillColor="#72FFFFFF" android:pathData="M29,60L40,49H64L39,74H31Q28,74 28,71Z M44,74L69,49L71,51L48,74Z"/>'
            if finish == 'Mesh':
                pattern = '<path android:strokeColor="#55000000" android:strokeWidth=".65" android:pathData="' + ''.join(f'M29,{y}H71' for y in range(51,74,2)) + '"/>'
            vector = src.replace('    <!-- Split',f'    <group android:pivotX="54" android:pivotY="54" android:rotation="{angle}">\n    <!-- Split').replace('</vector>','    </group>\n</vector>').replace('        <path android:fillColor="#FFDE83"', '        '+pattern+'\n        <path android:fillColor="#FFDE83"')
            (res/f'drawable/{asset}.xml').write_text(vector)
            (res/f'mipmap-anydpi-v26/{asset}.xml').write_text((res/'mipmap-anydpi-v26/ic_ice.xml').read_text().replace('ic_ice',asset))
            aliases.append(template.replace('IconIce','Icon'+key).replace('ic_ice',asset))
manifest.write_text(xml.replace(template, '        <!-- charms -->\n'+'\n'.join(aliases)+'\n        <!-- /charms -->\n'+template))
