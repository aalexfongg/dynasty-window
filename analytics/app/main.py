"""Analytics service entry point.

Hosts the trade assistant (an LLM agent over the Java API). The Monte Carlo simulation and
acceptance-likelihood
model arrive in phase 7. The Java API keeps working without this service.
"""

from fastapi import FastAPI

from app.assistant.routes import router as assistant_router

app = FastAPI(
    title="Dynasty Window Analytics",
    version="0.1.0",
    description="Trade assistant, season simulation and trade acceptance modeling.",
)
app.include_router(assistant_router)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP"}
