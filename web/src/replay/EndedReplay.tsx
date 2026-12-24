import type { ReplayDetail } from '../api/replays';
import { paths, type ReplayTab } from '../app/paths';
import { Banner } from '../design/Banner';
import { ButtonLink } from '../design/Button';
import { AlertIcon, CrossIcon } from '../design/icons';
import { Label } from '../design/Label';
import { Entrance } from '../design/motion';
import { Tabs } from '../design/Tabs';
import { CoverageTab } from './coverage/CoverageTab';
import { endedBanner } from './endedBanner';
import { HourGridCard } from './HourGridCard';
import { HoursTab } from './hours/HoursTab';
import { NotAMatchTab } from './not-a-match/NotAMatchTab';
import { OverviewTab } from './overview/OverviewTab';
import { reportTabs } from './reportTabs';
import styles from './ReplayPage.module.css';
import { RulesTab } from './rules/RulesTab';

type Props = {
  detail: ReplayDetail;
  tab: ReplayTab;
};

/** A replay that has ended: its report under tabs, or what is left to show when it has none. */
export function EndedReplay({ detail, tab }: Props) {
  const { replay, hours, report } = detail;
  const hoursTab = paths.replay(replay.id, 'hours');
  const banner = endedBanner(replay, report !== undefined);
  const standing = banner && (
    <Banner
      tone={banner.tone}
      icon={banner.tone === 'red' ? <CrossIcon size={20} /> : <AlertIcon size={20} />}
      title={banner.title}
      actions={
        report &&
        tab !== 'hours' &&
        (replay.hours.failed > 0 ? (
          <ButtonLink variant="outline" to={{ pathname: hoursTab, search: '?show=failed' }}>
            See the failed hours
          </ButtonLink>
        ) : (
          <ButtonLink variant="outline" to={hoursTab}>
            See the hours
          </ButtonLink>
        ))
      }
    >
      {banner.text}
    </Banner>
  );
  return (
    <>
      {report ? (
        <>
          <Tabs
            bare
            label="Report"
            tabs={reportTabs(report).map(({ tab: name, label, mark }) => ({
              to: paths.replay(replay.id, name),
              label,
              current: name === tab,
              mark: mark && <Label tone={mark.tone}>{mark.text}</Label>,
            }))}
          />
          {standing}
          <Entrance key={tab} className={styles.tabs}>
            {tab === 'overview' && <OverviewTab replay={replay} hours={hours} report={report} />}
            {tab === 'not-a-match' && <NotAMatchTab report={report} />}
            {tab === 'coverage' && <CoverageTab replay={replay} report={report} />}
            {tab === 'rules' && <RulesTab rules={report.rules} />}
            {tab === 'hours' && <HoursTab replay={replay} hours={hours} report={report} />}
          </Entrance>
        </>
      ) : (
        <>
          {standing}
          <HourGridCard title="Hours" replay={replay} hours={hours} />
        </>
      )}
    </>
  );
}
