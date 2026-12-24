import { Component, type ReactNode } from 'react';
import { Button } from '../design/Button';
import { Notice } from '../design/Notice';
import { Page } from '../design/Page';
import { PageHeader } from '../design/PageHeader';

type Props = {
  /** The path on screen. A page that failed is tried again when the reader goes elsewhere. */
  path: string;
  children: ReactNode;
};

/**
 * Keeps the frame on screen when a page cannot be shown. The code of a page is fetched when it is
 * first opened, and a tab left open across a new build asks for a file that is no longer there.
 */
export class PageBoundary extends Component<Props, { failed: boolean }> {
  override state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  override componentDidUpdate(previous: Props) {
    if (this.state.failed && previous.path !== this.props.path) this.setState({ failed: false });
  }

  override render() {
    if (!this.state.failed) return this.props.children;
    return (
      <Page>
        <PageHeader
          title="This page could not be loaded"
          actions={
            <Button
              onClick={() => {
                window.location.reload();
              }}
            >
              Reload
            </Button>
          }
        />
        <Notice tone="bad">
          The Replay Tool may have been updated since this tab was opened. Reload to get the page.
        </Notice>
      </Page>
    );
  }
}
