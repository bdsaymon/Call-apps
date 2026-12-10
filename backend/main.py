"""ASGI entrypoint for the Render-hosted SMFTA Apps Build FastAPI service."""

from app.fastapi_app import create_fastapi_app

# Fail during startup if FastAPI dependencies or application initialization are broken.
# Do not silently fall back to the legacy stdlib server, which does not expose the
# complete Android API contract.
app = create_fastapi_app()
