import sqlite3, sys
sys.dont_write_bytecode = True
def db(sql):
    c = sqlite3.connect(':memory:', isolation_level=None); c.execute('PRAGMA foreign_keys=ON'); c.executescript(sql); return c
def tryx(c, sql, a=()):
    try: return c.execute(sql, a).rowcount
    except sqlite3.IntegrityError as e: return 'ERR ' + str(e)
