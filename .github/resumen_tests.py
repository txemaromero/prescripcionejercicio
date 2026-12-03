"""Tabla Markdown con el total de tests de cada módulo, leída de sus informes de Surefire (para el resumen de CI).

Uso: python3 .github/resumen_tests.py <módulo> [<módulo>...]
"""
import glob
import sys
import xml.etree.ElementTree as ET

print("| Módulo | Tests | Fallos | Errores | Omitidos |")
print("|---|---|---|---|---|")
for modulo in sys.argv[1:]:
    totales = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
    for informe in glob.glob(modulo + "/target/surefire-reports/TEST-*.xml"):
        raiz = ET.parse(informe).getroot()
        for clave in totales:
            totales[clave] += int(raiz.get(clave, 0))
    print("| %s | %d | %d | %d | %d |" % (modulo, totales["tests"], totales["failures"], totales["errors"],
                                          totales["skipped"]))
