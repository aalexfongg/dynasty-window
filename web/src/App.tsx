import { useEffect, useState } from 'react'
import { fetchApiStatus, type ServiceStatus } from './api'

export default function App() {
  const [apiStatus, setApiStatus] = useState<ServiceStatus>('UNKNOWN')

  useEffect(() => {
    fetchApiStatus().then(setApiStatus)
  }, [])

  return (
    <main className="app">
      <h1>Dynasty Window</h1>
      <p>Project every team's window and find trades that help both sides.</p>
      <p className="status">
        API status: <strong data-testid="api-status">{apiStatus}</strong>
      </p>
      <footer>
        Player values courtesy of <a href="https://www.fantasycalc.com">FantasyCalc</a>. League data
        from <a href="https://sleeper.com">Sleeper</a>.
      </footer>
    </main>
  )
}
