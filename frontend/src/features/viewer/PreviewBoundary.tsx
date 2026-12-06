import { Component, type ReactNode } from 'react'

/** Shows a message when the 3D viewer crashes; it tries again when `resetKey` changes (another file was chosen). */
export class PreviewBoundary extends Component<{ children: ReactNode; resetKey?: string }, { failed: boolean }> {
  state = { failed: false }

  static getDerivedStateFromError() {
    return { failed: true }
  }

  componentDidUpdate(previous: { resetKey?: string }) {
    if (this.state.failed && previous.resetKey !== this.props.resetKey) this.setState({ failed: false })
  }

  render() {
    if (this.state.failed) return <p role="alert">The 3D preview could not start. You can still download the original.</p>
    return this.props.children
  }
}
