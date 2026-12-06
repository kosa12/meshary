import { Component, type ReactNode } from 'react'

export class PreviewBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false }

  static getDerivedStateFromError() {
    return { failed: true }
  }

  render() {
    if (this.state.failed) return <p role="alert">The 3D preview could not start. You can still download the original.</p>
    return this.props.children
  }
}
