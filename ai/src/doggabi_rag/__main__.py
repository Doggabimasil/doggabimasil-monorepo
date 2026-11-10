"""Run the single-request protocol worker with ``python -m doggabi_rag``."""

import sys

sys.dont_write_bytecode = True

from .worker import main


if __name__ == "__main__":
    main()
