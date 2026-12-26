import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import { Card, CardContent, CardHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { StatusBadge } from '../../components/ui/StatusBadge';
import { Spinner } from '../../components/ui/Spinner';
import { ErrorState } from '../../components/ui/ErrorState';
import { EmptyState } from '../../components/ui/EmptyState';
import {
  AppWindow,
  HardDrive,
  Plus,
  ArrowRight,
  ExternalLink,
  Cpu,
  Database,
  Sparkles,
  Activity
} from 'lucide-react';
import api from '../../api/axios';
import './Dashboard.css';

export const Dashboard = () => {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [stats, setStats] = useState(null);
  const [metrics, setMetrics] = useState(null);
  const [healthStatus, setHealthStatus] = useState('Checking...');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  const fetchDashboardData = async () => {
    setLoading(true);
    setError(null);
    try {
      const [statsRes, healthRes, metricsRes] = await Promise.all([
        api.get('/dashboard'),
        api.get('/health').catch(() => ({ data: { status: 'DOWN' } })),
        api.get('/metrics').catch(() => ({ data: null })),
      ]);
      setStats(statsRes.data);
      setHealthStatus(healthRes.data?.status || 'DOWN');
      setMetrics(metricsRes.data);
    } catch (err) {
      console.error('Failed to load dashboard statistics', err);
      setError('Unable to retrieve dashboard statistics from the server.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchDashboardData();
  }, []);

  const formatBytes = (bytes) => {
    if (bytes === null || bytes === undefined) return '—';
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
    return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`;
  };

  const formatUptime = (seconds) => {
    if (seconds === null || seconds === undefined) return '—';
    const hrs = Math.floor(seconds / 3600);
    const mins = Math.floor((seconds % 3600) / 60);
    const secs = seconds % 60;
    if (hrs > 0) return `${hrs}h ${mins}m`;
    if (mins > 0) return `${mins}m ${secs}s`;
    return `${secs}s`;
  };

  if (loading) {
    return (
      <div className="page-loading-center">
        <Spinner size={36} />
        <p className="loading-text">Loading dashboard metrics...</p>
      </div>
    );
  }

  if (error) {
    return (
      <div className="dashboard-page">
        <ErrorState
          title="Dashboard Error"
          message={error}
          onRetry={fetchDashboardData}
        />
      </div>
    );
  }

  return (
    <div className="dashboard-page">
      {/* Page Header */}
      <div className="page-header dashboard-header">
        <div>
          <h1 className="page-title">Good day, {user?.name}</h1>
          <p className="page-description">
            Overview of your applications and local runtime metrics.
          </p>
        </div>
        <div className="dashboard-quick-actions">
          <Button variant="secondary" onClick={() => navigate('/applications')}>
            View Applications
          </Button>
          <Button onClick={() => navigate('/applications/new')}>
            <Plus size={16} className="btn-icon-mr" />
            Create Application
          </Button>
        </div>
      </div>

      {/* Metrics Cards */}
      <div className="stats-grid">
        <Card className="stat-card-wrapper">
          <CardContent className="stat-card">
            <div className="stat-icon-wrapper bg-blue">
              <AppWindow size={24} className="text-blue" />
            </div>
            <div className="stat-content">
              <p className="stat-label">Total Applications</p>
              <h3 className="stat-value">{stats?.totalApplications ?? 0}</h3>
            </div>
          </CardContent>
        </Card>
      </div>

      {/* Main Panels */}
      <div className="dashboard-panels-grid">
        {/* Recent Applications */}
        <Card className="dashboard-panel-card">
          <CardHeader className="panel-header-with-link">
            <span>Recent Applications</span>
            {stats?.recentApplications?.length > 0 && (
              <button
                className="panel-view-all-link"
                onClick={() => navigate('/applications')}
              >
                <span>View all</span>
                <ArrowRight size={14} />
              </button>
            )}
          </CardHeader>
          <CardContent className="panel-card-content">
            {stats?.recentApplications && stats.recentApplications.length > 0 ? (
              <div className="dashboard-list">
                {stats.recentApplications.map((app) => (
                  <div
                    key={app.id}
                    className="dashboard-list-item"
                    onClick={() => navigate(`/applications/${app.id}`)}
                  >
                    <div className="list-item-main">
                      <h4 className="list-item-title">{app.name}</h4>
                      <div className="list-item-meta">
                        {app.repositoryUrl ? (
                          <span className="repo-link-preview">
                            <ExternalLink size={12} />
                            {app.repositoryUrl.replace(/^https?:\/\//, '')}
                          </span>
                        ) : (
                          <span>No repository linked</span>
                        )}
                      </div>
                    </div>
                    <div className="list-item-end">
                      <StatusBadge status={app.deploymentStatus} />
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <EmptyState
                icon={AppWindow}
                title="No applications yet"
                description="Create your first application to start managing your services."
                actionText="Create Application"
                onAction={() => navigate('/applications/new')}
              />
            )}
          </CardContent>
        </Card>
      </div>

      {/* Local Runtime Metrics */}
      {metrics && (
        <Card className="local-metrics-card">
          <CardHeader className="panel-header-with-link">
            <span className="metrics-header-title">
              <Activity size={16} />
              <span>Local Application Metrics</span>
            </span>
            <div className="dashboard-quick-actions">
              <span className="metrics-source-pill">
                Local JVM &amp; Disk (CloudWatch replaced)
              </span>
              <div className="system-health-pill">
                <span className={`health-dot ${healthStatus === 'UP' ? 'bg-success' : 'bg-danger'}`} />
                <span className="health-text">API {healthStatus}</span>
              </div>
            </div>
          </CardHeader>
          <CardContent>
            <div className="local-metrics-grid">
              <div className="local-metric-item">
                <span className="local-metric-label">
                  <Cpu size={13} /> JVM Heap Usage
                </span>
                <span className="local-metric-value">
                  {metrics.memory?.usedPercent ?? 0}%
                </span>
                <span className="local-metric-sub">
                  {formatBytes(metrics.memory?.usedBytes)} / {formatBytes(metrics.memory?.maxBytes)}
                </span>
              </div>

              <div className="local-metric-item">
                <span className="local-metric-label">
                  <HardDrive size={13} /> Disk &amp; Local Storage
                </span>
                <span className="local-metric-value">
                  {metrics.disk?.usedPercent ?? 0}% used
                </span>
                <span className="local-metric-sub">
                  Uploads: {formatBytes(metrics.storage?.usedBytes)}
                </span>
              </div>

              <div className="local-metric-item">
                <span className="local-metric-label">
                  <Database size={13} /> Database &amp; Uptime
                </span>
                <span className="local-metric-value">
                  MySQL {metrics.databaseStatus || 'UNKNOWN'}
                </span>
                <span className="local-metric-sub">
                  Uptime: {formatUptime(metrics.uptimeSeconds)} • {metrics.runtime?.availableProcessors ?? 1} vCPU
                </span>
              </div>

              <div className="local-metric-item">
                <span className="local-metric-label">
                  <Sparkles size={13} /> Gemini Free Tier AI
                </span>
                <span className="local-metric-value">
                  {metrics.ai?.configured ? 'Configured' : 'Not Configured'}
                </span>
                <span className="local-metric-sub">
                  {metrics.ai?.provider} • {metrics.ai?.model}
                </span>
              </div>
            </div>
          </CardContent>
        </Card>
      )}
    </div>
  );
};
