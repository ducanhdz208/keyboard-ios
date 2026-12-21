# SPDX-License-Identifier: GPL-3.0-only
"""Where the auto-correct builders read and write. KEYBOARD_DATA is a folder outside the repository."""
import os
from pathlib import Path
ROOT = str(Path(__file__).resolve().parents[2]) + '/'
DOWNLOADS = os.path.join(os.environ['KEYBOARD_DATA'], 'downloads', '')
WORK = os.path.join(os.environ['KEYBOARD_DATA'], 'work', '')
