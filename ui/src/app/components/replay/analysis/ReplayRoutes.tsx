import { Fragment, useEffect, useMemo, useState } from 'react';
import { CircleMarker, MapContainer, Polyline, TileLayer, Tooltip as MapTooltip, useMap } from 'react-leaflet';
import L from 'leaflet';
import { CartesianGrid, ResponsiveContainer, Scatter, ScatterChart, Tooltip, XAxis, YAxis } from 'recharts';
import type { ReplayAnalysis, ReplayPointSeries } from '../../../types';
import { formatInteger } from '../../../core/replayFormat';
import { ANALYSIS_POINT_LIMIT, formatNumber, pointVariables } from '../../../core/replayAnalysis';
import { CustomDropdown } from '../../ui/custom-dropdown';
import { Slider } from '../../ui/slider';
import { OfflineGridOverlay } from '../../workspace/variables/config/mapShared';
import { useCanvasPalette } from '../../workspace/variables/config/canvasPalette';
import { AnalysisCard, ChartLegend, EmptyChart, TooltipBox } from './AnalysisCard';
import { AXIS_STROKE, AXIS_TICK, GRID_STROKE, tipRow, type ChartTipProps } from './chartStyle';

interface ReplayRoutesProps {
  analysis: ReplayAnalysis;
  flowNames: Record<string, string>;
  colors: Record<string, string>;
}

const DROPDOWN = 'h-7 min-w-32 rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] px-2 text-[11px] text-[var(--c-tx1)] flex items-center justify-between gap-2';
/** Dots drawn on each route; the line still goes through every point kept. */
const DOTS_PER_ROUTE = 60;

/** The points of a route up to a share of its messages (0..100). */
function upTo(points: [number, number][], percent: number): [number, number][] {
  return points.slice(0, Math.max(1, Math.ceil((points.length * percent) / 100)));
}

/** Whether the app is online: the map tiles need it, and a grid takes their place without it. */
function useOnline(): boolean {
  const [online, setOnline] = useState(() => navigator.onLine);
  useEffect(() => {
    const on = () => setOnline(true);
    const off = () => setOnline(false);
    window.addEventListener('online', on);
    window.addEventListener('offline', off);
    return () => {
      window.removeEventListener('online', on);
      window.removeEventListener('offline', off);
    };
  }, []);
  return online;
}

/** Fits the map to the routes the first time they are drawn, and again when they change. */
function FitRoutes({ series }: Readonly<{ series: ReplayPointSeries[] }>) {
  const map = useMap();
  useEffect(() => {
    const bounds = L.latLngBounds(series.flatMap((route) => route.points));
    if (bounds.isValid()) map.fitBounds(bounds, { padding: [30, 30], maxZoom: 17, animate: false });
  }, [map, series]);
  return null;
}

/**
 * The routes of a point variable: latitude and longitude on the map of the route editor, x and y
 * on a plane. The slider shows each route up to a share of its messages.
 */
export function ReplayRoutes({ analysis, flowNames, colors }: Readonly<ReplayRoutesProps>) {
  const names = useMemo(() => pointVariables(analysis.points), [analysis.points]);
  const [picked, setPicked] = useState<string | null>(null);
  const [percent, setPercent] = useState(100);
  const name = picked !== null && names.includes(picked) ? picked : names[0];
  const series = useMemo(() => analysis.points.filter((route) => route.name === name), [analysis.points, name]);

  const title = 'Routes';
  if (!name) {
    return (
      <AnalysisCard title={title} subtitle="point variables">
        <EmptyChart>No point variables in these messages.</EmptyChart>
      </AnalysisCard>
    );
  }
  const geographic = series.some((route) => route.geographic);
  const flowsText = series.map((route) => flowNames[route.flowId] ?? route.flowId).join(', ');
  const thinned = series.some((route) => route.count > route.points.length);
  const legend = series.map((route) => ({ label: flowNames[route.flowId] ?? route.flowId, color: colors[route.flowId] }));

  return (
    <AnalysisCard
      title={title}
      subtitle={`${name} of ${flowsText}`}
      controls={names.length > 1 && (
        <CustomDropdown value={name} onChange={setPicked} options={names.map((option) => ({ value: option, label: option }))} triggerClassName={DROPDOWN} />
      )}
    >
      {legend.length > 1 && <ChartLegend items={legend} />}
      {geographic
        ? <GeoRoutes series={series} percent={percent} flowNames={flowNames} colors={colors} />
        : <PlaneRoutes series={series} percent={percent} flowNames={flowNames} colors={colors} />}
      <label className="flex items-center gap-3 text-[10px] text-[var(--c-tx4)]">
        <span className="shrink-0">Up to {percent}% of the messages</span>
        <Slider
          thumbLabel="Show the routes up to a share of the messages"
          min={1}
          max={100}
          step={1}
          value={[percent]}
          onValueChange={([value]) => setPercent(value)}
          className="flex-1"
        />
      </label>
      <p className="m-0 text-[10px] text-[var(--c-tx4)]">
        {thinned
          ? `Up to ${formatInteger(ANALYSIS_POINT_LIMIT)} points of each flow, taken evenly from its messages; the ring marks where each route starts.`
          : 'Every point sent; the ring marks where each route starts.'}
      </p>
    </AnalysisCard>
  );
}

interface RoutesProps {
  series: ReplayPointSeries[];
  percent: number;
  flowNames: Record<string, string>;
  colors: Record<string, string>;
}

function GeoRoutes({ series, percent, flowNames, colors }: Readonly<RoutesProps>) {
  const online = useOnline();
  const palette = useCanvasPalette();
  return (
    <div
      role="img"
      aria-label={`Map of the routes of ${series.map((route) => flowNames[route.flowId] ?? route.flowId).join(', ')}`}
      className="h-64 rounded overflow-hidden border border-[var(--c-br2)]"
    >
      <MapContainer
        center={[0, 0]}
        zoom={2}
        minZoom={2}
        scrollWheelZoom
        preferCanvas
        style={{ height: '100%', width: '100%', background: palette.deepBackground }}
      >
        <FitRoutes series={series} />
        {online ? (
          <TileLayer
            attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
            url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
            subdomains={['a', 'b', 'c']}
            noWrap
            maxZoom={19}
          />
        ) : <OfflineGridOverlay />}
        {series.map((route) => {
          const shown = upTo(route.points, percent);
          const color = colors[route.flowId];
          const step = Math.max(1, Math.ceil(shown.length / DOTS_PER_ROUTE));
          return (
            <Fragment key={route.flowId}>
              <Polyline positions={shown} pathOptions={{ color, weight: 3, opacity: 0.55 }} />
              {/* Points of a route never move or reorder: their place in it is their identity */}
              {shown.flatMap((point, at) => (at % step === 0 ? [{ at, point }] : [])).map((dot) => (
                <CircleMarker key={dot.at} center={dot.point} radius={3} pathOptions={{ color, fillColor: color, fillOpacity: 1, weight: 0 }} />
              ))}
              <CircleMarker center={shown[0]} radius={6} pathOptions={{ color, weight: 2.5, fillColor: '#ffffff', fillOpacity: 1 }}>
                <MapTooltip permanent direction="right" offset={[8, 0]}>{flowNames[route.flowId] ?? route.flowId}</MapTooltip>
              </CircleMarker>
            </Fragment>
          );
        })}
      </MapContainer>
    </div>
  );
}

interface PlanePoint {
  x: number;
  y: number;
}

function PlaneRoutes({ series, percent, flowNames, colors }: Readonly<RoutesProps>) {
  const tooltip = (props: ChartTipProps<PlanePoint>) => {
    const point = tipRow(props);
    return point ? <TooltipBox title="point" rows={[{ label: 'x · y', value: `${formatNumber(point.x)} · ${formatNumber(point.y)}` }]} /> : null;
  };
  return (
    <div role="img" aria-label={`Plane of the routes of ${series.map((route) => flowNames[route.flowId] ?? route.flowId).join(', ')}`}>
      <ResponsiveContainer width="100%" height={256}>
        <ScatterChart margin={{ top: 8, right: 10, bottom: 0, left: 0 }}>
          <CartesianGrid stroke={GRID_STROKE} />
          <XAxis type="number" dataKey="x" name="x" tick={AXIS_TICK} stroke={AXIS_STROKE} domain={['auto', 'auto']} tickFormatter={formatNumber} />
          <YAxis type="number" dataKey="y" name="y" tick={AXIS_TICK} stroke={AXIS_STROKE} width={52} domain={['auto', 'auto']} tickFormatter={formatNumber} />
          <Tooltip content={tooltip} cursor={{ stroke: AXIS_STROKE }} />
          {series.map((route) => (
            <Scatter
              key={route.flowId}
              data={upTo(route.points, percent).map(([x, y]) => ({ x, y }))}
              fill={colors[route.flowId]}
              line={{ stroke: colors[route.flowId], strokeWidth: 2, strokeOpacity: 0.55 }}
              shape="circle"
              isAnimationActive={false}
            />
          ))}
        </ScatterChart>
      </ResponsiveContainer>
    </div>
  );
}
