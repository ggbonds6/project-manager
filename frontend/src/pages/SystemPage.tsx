import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Empty,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Select,
  Space,
  Spin,
  Table,
  Tabs,
  Tag,
  Tooltip,
  Tree,
  message,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import type { DataNode } from 'antd/es/tree';
import {
  ApartmentOutlined,
  DeleteOutlined,
  EditOutlined,
  KeyOutlined,
  PlusOutlined,
  ReloadOutlined,
} from '@ant-design/icons';
import { systemApi } from '@/api/system';
import { useFormModal } from '@/components/useFormModal';
import FlowTemplateDesigner from '@/components/FlowTemplateDesigner';
import { useAuth } from '@/store/auth';
import { fmtDateTime } from '@/utils/format';
import { AdminUser, BIZ_TYPES, DictRow, DictTypeInfo, LogRow, ProjectOption } from '@/types/system';
import { PageResult } from '@/types';

const ROLE_OPTIONS = [
  { value: 'ADMIN', label: '管理员' },
  { value: 'MANAGER', label: '项目经办人' },
  { value: 'VIEWER', label: '领导(只读)' },
  { value: 'VENDOR', label: '厂商' },
  { value: 'SUPERVISOR', label: '监理' },
];

const ROLE_HINT: Record<string, string> = {
  ADMIN: '全量数据 + 用户管理/字典/模板/合同/付款',
  MANAGER: '分配范围内全部可写；未分配则看不到任何项目',
  VIEWER: '只读；未分配项目时可见全量，分配后只见分配范围',
  VENDOR: '分配范围内推进阶段/上传交付物/触发解析；未分配则不可见',
  SUPERVISOR: '分配范围内确认阶段/上传监理报告/触发解析；未分配则不可见',
};

export default function SystemPage() {
  const { user } = useAuth();
  if (user?.role !== 'ADMIN') {
    return <Alert type="warning" showIcon message="仅管理员可访问系统管理" style={{ marginTop: 12 }} />;
  }
  return (
    <Tabs
      items={[
        { key: 'users', label: '用户管理', children: <UsersTab /> },
        { key: 'dicts', label: '基础字典', children: <DictsTab /> },
        { key: 'templates', label: '流程模板', children: <FlowTemplateDesigner /> },
        { key: 'logs', label: '操作日志', children: <LogsTab /> },
      ]}
    />
  );
}

/* ==================== 用户管理 ==================== */

function UsersTab() {
  const { open, el } = useFormModal();
  const [rows, setRows] = useState<AdminUser[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(10);
  const [keyword, setKeyword] = useState('');
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await systemApi.users({ page, size, keyword: keyword || undefined });
      setRows(res.records);
      setTotal(res.total);
    } finally {
      setLoading(false);
    }
  }, [page, size, keyword]);

  useEffect(() => {
    load();
  }, [load]);

  const editUser = (row: AdminUser) => {
    open(
      `编辑用户：${row.account}`,
      [
        { name: 'name', label: '姓名', el: <Input />, rules: [{ required: true }] },
        { name: 'role', label: '角色', el: <Select options={ROLE_OPTIONS} />, rules: [{ required: true }] },
        {
          name: 'status',
          label: '状态',
          el: (
            <Select
              options={[
                { value: 1, label: '启用' },
                { value: 0, label: '停用' },
              ]}
            />
          ),
          rules: [{ required: true }],
        },
      ],
      { name: row.name, role: row.role, status: row.status },
      async (values) => {
        await systemApi.updateUser(row.id, {
          name: String(values.name),
          role: String(values.role),
          status: Number(values.status),
        });
        message.success('已保存');
        load();
      },
    );
  };

  const createUser = () => {
    open(
      '新增用户',
      [
        { name: 'account', label: '账号', el: <Input />, rules: [{ required: true, message: '请输入账号' }] },
        { name: 'name', label: '姓名', el: <Input />, rules: [{ required: true, message: '请输入姓名' }] },
        { name: 'role', label: '角色', el: <Select options={ROLE_OPTIONS} />, rules: [{ required: true }] },
        {
          name: 'password',
          label: '初始密码',
          el: <Input.Password />,
          rules: [{ required: true, message: '请输入初始密码' }],
        },
      ],
      { role: 'MANAGER' },
      async (values) => {
        await systemApi.createUser({
          account: String(values.account).trim(),
          name: String(values.name).trim(),
          role: String(values.role),
          password: String(values.password),
        });
        message.success('已创建');
        load();
      },
    );
  };

  const resetPwd = (row: AdminUser) => {
    open(
      `重置密码：${row.account}`,
      [{ name: 'password', label: '新密码', el: <Input.Password />, rules: [{ required: true, message: '请输入新密码' }] }],
      {},
      async (values) => {
        await systemApi.resetPassword(row.id, String(values.password));
        message.success('密码已重置');
      },
    );
  };

  const [assignTarget, setAssignTarget] = useState<AdminUser | null>(null);

  const columns: ColumnsType<AdminUser> = [
    { title: '账号', dataIndex: 'account', width: 150 },
    { title: '姓名', dataIndex: 'name', width: 140 },
    {
      title: '角色',
      dataIndex: 'role',
      width: 140,
      render: (v: string) => (
        <Tooltip title={ROLE_HINT[v]}>
          <Tag color={v === 'ADMIN' ? 'red' : v === 'MANAGER' ? 'blue' : v === 'VENDOR' ? 'orange' : v === 'SUPERVISOR' ? 'purple' : 'default'}>
            {ROLE_OPTIONS.find((o) => o.value === v)?.label || v}
          </Tag>
        </Tooltip>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (v: number) => (v === 1 ? <Tag color="green">启用</Tag> : <Tag>停用</Tag>),
    },
    { title: '最后登录', dataIndex: 'lastLoginTime', width: 180, render: fmtDateTime },
    {
      title: '操作',
      key: 'op',
      width: 220,
      render: (_, row) => (
        <Space size={4}>
          <Button size="small" type="link" icon={<EditOutlined />} onClick={() => editUser(row)}>
            编辑
          </Button>
          <Button size="small" type="link" icon={<KeyOutlined />} onClick={() => resetPwd(row)}>
            重置密码
          </Button>
          {row.role !== 'ADMIN' && (
            <Button size="small" type="link" icon={<ApartmentOutlined />} onClick={() => setAssignTarget(row)}>
              分配项目
            </Button>
          )}
          <Popconfirm
            title={`删除用户 ${row.account}？`}
            onConfirm={async () => {
              await systemApi.deleteUser(row.id);
              load();
            }}
          >
            <Button size="small" type="link" danger icon={<DeleteOutlined />}>
              删除
            </Button>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  return (
    <Card size="small">
      <Space style={{ marginBottom: 12 }}>
        <Input.Search
          placeholder="账号/姓名"
          allowClear
          style={{ width: 220 }}
          onSearch={(v) => {
            setKeyword(v);
            setPage(1);
          }}
        />
        <Button type="primary" icon={<PlusOutlined />} onClick={createUser}>
          新增用户
        </Button>
      </Space>
      <Table<AdminUser>
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={{
          current: page,
          pageSize: size,
          total,
          showSizeChanger: true,
          onChange: (p, s) => {
            setPage(p);
            setSize(s);
          },
        }}
      />
      {el}
      <AssignProjectsModal
        user={assignTarget}
        onClose={() => setAssignTarget(null)}
        onSaved={() => {
          setAssignTarget(null);
          load();
        }}
      />
    </Card>
  );
}

/* ==================== 分配项目（用户数据权限） ==================== */

/** 把平铺项目列表（含 parentId）构建成 Tree 数据源；孤儿（父被删）按顶层处理 */
function buildProjectTree(list: ProjectOption[]): DataNode[] {
  const nodes = new Map<number, DataNode>();
  for (const p of list) {
    nodes.set(p.id, { key: p.id, title: `${p.name}（${p.type === 'HW' ? '硬件' : '软件'}）` });
  }
  const roots: DataNode[] = [];
  for (const p of list) {
    const node = nodes.get(p.id)!;
    if (p.parentId != null && nodes.has(p.parentId)) {
      const parent = nodes.get(p.parentId)! as DataNode & { children?: DataNode[] };
      parent.children = parent.children || [];
      parent.children.push(node);
    } else {
      roots.push(node);
    }
  }
  return roots;
}

function AssignProjectsModal({
  user,
  onClose,
  onSaved,
}: {
  user: AdminUser | null;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [options, setOptions] = useState<ProjectOption[]>([]);
  const [checked, setChecked] = useState<number[]>([]);

  useEffect(() => {
    if (!user) return;
    setLoading(true);
    Promise.all([systemApi.projectOptions(), systemApi.userProjects(user.id)])
      .then(([opts, ids]) => {
        setOptions(opts);
        setChecked(ids);
      })
      .finally(() => setLoading(false));
  }, [user]);

  const treeData = useMemo(() => buildProjectTree(options), [options]);

  const save = async () => {
    if (!user) return;
    setSaving(true);
    try {
      await systemApi.assignUserProjects(user.id, checked);
      message.success(checked.length ? `已分配 ${checked.length} 个项目` : '已清空分配');
      onSaved();
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title={`分配项目：${user?.name || ''}（${user?.account || ''}）`}
      open={!!user}
      onCancel={onClose}
      onOk={save}
      okText="保存"
      confirmLoading={saving}
      width={520}
      destroyOnClose
    >
      <Alert
        style={{ marginBottom: 12 }}
        type="info"
        showIcon
        message="勾选父项目时子项目一并可见；不勾任何项目 = 该用户登录后看不到任何项目。管理员无需分配（全量可见）。"
      />
      {loading ? (
        <div style={{ textAlign: 'center', padding: 24 }}>
          <Spin />
        </div>
      ) : options.length === 0 ? (
        <Empty description="还没有项目，请先创建项目" />
      ) : (
        <Tree
          checkable
          defaultExpandAll
          selectable={false}
          treeData={treeData}
          checkedKeys={checked}
          onCheck={(keys) => setChecked(keys as number[])}
        />
      )}
    </Modal>
  );
}

/* ==================== 基础字典 ==================== */

function DictsTab() {
  const { open, el } = useFormModal();
  const [types, setTypes] = useState<DictTypeInfo[]>([]);
  const [type, setType] = useState<string | undefined>();
  const [rows, setRows] = useState<DictRow[]>([]);
  const [loading, setLoading] = useState(false);

  const loadTypes = useCallback(async () => {
    const ts = await systemApi.dictTypes();
    setTypes(ts);
    return ts;
  }, []);

  useEffect(() => {
    loadTypes().then((ts) => {
      if (!type && ts.length) setType(ts[0].type);
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const loadItems = useCallback(async () => {
    if (!type) {
      setRows([]);
      return;
    }
    setLoading(true);
    try {
      setRows(await systemApi.dictList(type));
    } finally {
      setLoading(false);
    }
  }, [type]);

  useEffect(() => {
    loadItems();
  }, [loadItems]);

  const editItem = (row: DictRow | null) => {
    open(
      row ? `编辑字典项：${row.name}` : '新增字典项',
      [
        {
          name: 'dictType',
          label: '类型编码',
          el: <Input placeholder="如 OWNER_UNIT" disabled={!!type} />,
          rules: [{ required: true, message: '请输入类型编码' }],
        },
        { name: 'code', label: '编码', el: <Input />, rules: [{ required: true }] },
        { name: 'name', label: '名称', el: <Input />, rules: [{ required: true }] },
        { name: 'sortNo', label: '排序号', el: <InputNumber min={0} style={{ width: '100%' }} /> },
      ],
      { dictType: row?.dictType ?? type, code: row?.code, name: row?.name, sortNo: row?.sortNo ?? 0 },
      async (values) => {
        const data = {
          dictType: String(values.dictType).trim(),
          code: String(values.code).trim(),
          name: String(values.name).trim(),
          sortNo: Number(values.sortNo ?? 0),
        };
        if (row?.id) {
          await systemApi.updateDict(row.id, data);
        } else {
          await systemApi.createDict(data);
        }
        message.success('已保存');
        setType(data.dictType);
        loadItems();
        loadTypes();
      },
    );
  };

  const columns: ColumnsType<DictRow> = [
    { title: '编码', dataIndex: 'code', width: 180 },
    { title: '名称', dataIndex: 'name' },
    { title: '排序', dataIndex: 'sortNo', width: 90, align: 'right' },
    {
      title: '操作',
      key: 'op',
      width: 150,
      render: (_, row) => (
        <Space size={4}>
          <Button size="small" type="link" icon={<EditOutlined />} onClick={() => editItem(row)}>
            编辑
          </Button>
          <Popconfirm
            title="删除该字典项？"
            onConfirm={async () => {
              await systemApi.deleteDict(row.id!);
              loadItems();
            }}
          >
            <Button size="small" type="link" danger icon={<DeleteOutlined />}>
              删除
            </Button>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  return (
    <Card size="small">
      <Space style={{ marginBottom: 12 }}>
        <Select
          style={{ width: 260 }}
          placeholder="选择字典类型"
          value={type}
          onChange={setType}
          options={types.map((t) => ({ value: t.type, label: `${t.type}（${t.count}）` }))}
        />
        <Button type="primary" icon={<PlusOutlined />} onClick={() => editItem(null)}>
          新增字典项
        </Button>
        <Button
          icon={<ReloadOutlined />}
          onClick={() => {
            loadTypes();
            loadItems();
          }}
        />
      </Space>
      <Table<DictRow>
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={false}
        locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} /> }}
      />
      {el}
    </Card>
  );
}

function LogsTab() {
  const [rows, setRows] = useState<LogRow[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(15);
  const [userName, setUserName] = useState('');
  const [bizType, setBizType] = useState<string | undefined>();
  const [action, setAction] = useState('');
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res: PageResult<LogRow> = await systemApi.logs({
        page,
        size,
        userName: userName || undefined,
        bizType,
        action: action || undefined,
      });
      setRows(res.records);
      setTotal(res.total);
    } finally {
      setLoading(false);
    }
  }, [page, size, userName, bizType, action]);

  useEffect(() => {
    load();
  }, [load]);

  const columns: ColumnsType<LogRow> = [
    { title: 'ID', dataIndex: 'id', width: 90 },
    { title: '时间', dataIndex: 'createTime', width: 180, render: fmtDateTime },
    { title: '用户', dataIndex: 'userName', width: 130, render: (v?: string | null) => v || '系统' },
    {
      title: '类型',
      dataIndex: 'bizType',
      width: 120,
      render: (v?: string) => (v ? <Tag>{BIZ_TYPES.find((b) => b.value === v)?.label || v}</Tag> : '-'),
    },
    {
      title: '动作',
      dataIndex: 'action',
      width: 150,
      render: (v?: string) => (v ? <Tag color="blue">{v}</Tag> : '-'),
    },
    { title: '详情', dataIndex: 'detail', ellipsis: true },
  ];

  return (
    <Card size="small">
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search
          placeholder="操作人"
          allowClear
          style={{ width: 150 }}
          onSearch={(v) => {
            setUserName(v);
            setPage(1);
          }}
        />
        <Input.Search
          placeholder="动作（如 CREATE）"
          allowClear
          style={{ width: 180 }}
          onSearch={(v) => {
            setAction(v);
            setPage(1);
          }}
        />
        <Select
          style={{ width: 140 }}
          placeholder="业务类型"
          allowClear
          value={bizType}
          onChange={(v) => {
            setBizType(v);
            setPage(1);
          }}
          options={BIZ_TYPES}
        />
        <Button icon={<ReloadOutlined />} onClick={load}>
          查询
        </Button>
      </Space>
      <Table<LogRow>
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        scroll={{ x: 1000 }}
        pagination={{
          current: page,
          pageSize: size,
          total,
          showSizeChanger: true,
          onChange: (p, s) => {
            setPage(p);
            setSize(s);
          },
        }}
      />
    </Card>
  );
}
