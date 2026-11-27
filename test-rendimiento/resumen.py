#!/usr/bin/env python3
"""Resume una corrida de Locust (salidas/<nombre>_stats.csv y _failures.csv) en una tabla de texto."""
import csv
import sys

nombre = sys.argv[1]
print(f"{'petición':58} {'n':>6} {'fallas':>6} {'p50':>6} {'p95':>6} {'p99':>6} {'máx':>7} {'/s':>6}")
for f in csv.DictReader(open(f"salidas/{nombre}_stats.csv")):
    if int(f["Request Count"]) == 0:
        continue
    print(f"{(f['Type'] + ' ' + f['Name'])[:58]:58} {f['Request Count']:>6} {f['Failure Count']:>6} {f['50%']:>6} "
          f"{f['95%']:>6} {f['99%']:>6} {float(f['Max Response Time']):>7.0f} {float(f['Requests/s']):>6.2f}")
fallas = list(csv.DictReader(open(f"salidas/{nombre}_failures.csv")))
print("--- fallas:" + (" ninguna" if not fallas else ""))
for f in fallas:
    print(f"  {f['Occurrences']:>4}  {f['Name'][:45]:45} {f['Error'][:90]}")
