"""선반 창고(V143~V146)와 그 뒤 4차 파일을 자료가 든 DB에 얹는다. 본문은 test_upgrade_db.py. 17번 세션"""
import os, runpy
os.environ["UP_START"] = "143"
runpy.run_path(os.path.join(os.path.dirname(os.path.abspath(__file__)), "test_upgrade_db.py"), run_name="__main__")
