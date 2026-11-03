#!/usr/bin/env python3
"""Fixed packaged entrypoint for the backend's absolute script-path configuration."""

import sys

sys.dont_write_bytecode = True

from doggabi_rag.worker import main


if __name__ == "__main__":
    main()
