"""Analytics service entry point.

The Monte Carlo simulation and acceptance-likelihood model arrive in phase 7.
The Java API keeps working without this service; it only calls it for those features.
"""

from fastapi import FastAPI

app = FastAPI(
    title="Dynasty Window Analytics",
    version="0.1.0",
    description="Season simulation and trade acceptance modeling for Dynasty Window.",
)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP"}
