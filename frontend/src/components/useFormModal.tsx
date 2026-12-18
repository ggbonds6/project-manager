import { ReactNode, useEffect, useState } from 'react';
import { Divider, Form, Modal } from 'antd';
import type { Rule } from 'antd/es/form';

export interface FieldDef {
  name: string;
  label: string;
  el: ReactNode;
  rules?: Rule[];
  /**
   * 分组标题（可选）：同一 section 的字段在视觉上归为一组。
   *
   * <p>为什么需要：合同这类表单有 20+ 字段，平铺会让人找不到重点——
   * 金额、工期、质保、收款混在一起，填错率明显升高。分组只改版式，不改数据。
   */
  section?: string;
}

interface ModalState {
  title: string;
  fields: FieldDef[];
  initial: Record<string, unknown>;
  onSave: (values: Record<string, never>) => Promise<void> | void;
  /** 弹窗宽度（默认 560） */
  width?: number;
  /** 表单上方的自定义区域（例如「从 AI 解析加载」这类一次性动作） */
  banner?: ReactNode;
}

/**
 * 通用“表单弹窗”hook：每个使用它的组件内部挂载一个 Modal + Form。
 */
export function useFormModal() {
  const [state, setState] = useState<ModalState | null>(null);
  const [form] = Form.useForm();
  const [saving, setSaving] = useState(false);

  const open = (
    title: string,
    fields: FieldDef[],
    initial: Record<string, unknown>,
    onSave: ModalState['onSave'],
    width?: number,
    banner?: ReactNode,
  ) => {
    setState({ title, fields, initial, onSave, width, banner });
  };

  /**
   * 回显关键：必须等 state 更新、Form 用新的 initialValues 渲染之后再重置，
   * 否则会重置成上一次的值（表现为"编辑时总显示第一次点开的数据"）。
   *
   * 原因：Form 实例在本 hook 中创建，跨多次打开是同一个 store；
   * 而 rc-field-form 在 initialValues 变化时只更新内部记录，**不会自动填充已有字段**，
   * 因此需要在渲染后手动 reset（清掉上次残留）+ setFieldsValue（填入本次值）。
   */
  useEffect(() => {
    if (!state) {
      return;
    }
    form.resetFields();
    form.setFieldsValue(state.initial);
  }, [state, form]);

  const close = () => setState(null);

  const el = state ? (
    <Modal
      title={state.title}
      open
      width={state.width ?? 560}
      okText="保存"
      cancelText="取消"
      confirmLoading={saving}
      onCancel={close}
      onOk={() =>
        form
          .validateFields()
          .then(async (values) => {
            setSaving(true);
            try {
              await state.onSave(values as Record<string, never>);
              close();
            } finally {
              setSaving(false);
            }
          })
          .catch(() => undefined)
      }
      destroyOnClose
    >
      {state.banner ? <div style={{ marginBottom: 12 }}>{state.banner}</div> : null}
      <Form
        form={form}
        labelCol={{ span: 6 }}
        wrapperCol={{ span: 17 }}
        style={{ marginTop: 12 }}
        initialValues={state.initial}
      >
        {state.fields.map((f, i) => (
          <div key={f.name}>
            {f.section && (i === 0 || state.fields[i - 1].section !== f.section) ? (
              <Divider orientation="left" orientationMargin={0} style={{ margin: '10px 0 14px', fontSize: 13 }}>
                {f.section}
              </Divider>
            ) : null}
            <Form.Item name={f.name} label={f.label} rules={f.rules}>
              {f.el}
            </Form.Item>
          </div>
        ))}
      </Form>
    </Modal>
  ) : null;

  // 暴露 form 实例：调用方需要在弹窗内“一键填充”（如从 AI 解析加载）时直接 setFieldsValue
  return { open, el, form };
}
