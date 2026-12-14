import { Link, Outlet } from 'react-router'

export function Layout() {
  return (
    <>
      <a href="#main" className="skip-link">
        Skip to content
      </a>
      <header className="app-header">
        <Link to="/" viewTransition className="brand" aria-label="Dynasty Window home">
          <span className="brand-mark" aria-hidden="true" />
          Dynasty Window
        </Link>
      </header>
      <main id="main">
        <Outlet />
      </main>
    </>
  )
}

export function NotFound() {
  return (
    <div className="page">
      <h1 className="page-title">Page not found</h1>
      <p>
        <Link to="/">Back to your leagues</Link>
      </p>
    </div>
  )
}
