#!/bin/bash
# The runtime's sources: J2ME Loader's MIDP/vendor APIs and its jar->dex converter, without its own UI.
cd "$(dirname "$0")/.."
J=app/src/main/java
{
  find $J/javax $J/com $J/org $J/mmpp $J/ru/woesss/j2me/jar $J/ru/woesss/j2me/mmapi $J/ru/woesss/j2me/micro3d -name '*.java'
  echo $J/ru/woesss/j2me/installer/ConverterException.java
  for f in Config ProfileModel ProfilesManager ShaderInfo Profile; do echo $J/ru/playsoftware/j2meloader/config/$f.java; done
  for f in FileUtils IOUtils PNGUtils Constants ZipUtils XmlUtils FastXmlSerializer SparseIntArrayAdapter; do echo $J/ru/playsoftware/j2meloader/util/$f.java; done
  find dexlib/src/main/java -name '*.java'
  find youdian/src -name '*.java'
} | tr ' ' '\n' | grep -v '^$' | grep -v -f youdian/excluded.txt
